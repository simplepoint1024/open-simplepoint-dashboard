package org.simplepoint.plugin.contacts.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsExportResult;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;

/**
 * Generates privacy-filtered CSV and vCard 3.0 contact exports with spreadsheet formula-injection
 * neutralization and bounded page collection.
 */
final class ContactsExportSupport {

  private static final int MAX_EXPORT_PAGES = 4;
  private static final int EXPORT_PAGE_SIZE = 500;
  private static final Set<String> SUPPORTED_FORMATS = Set.of("csv", "vcard");
  private static final Set<String> SUPPORTED_SCOPES = Set.of("organization", "external");

  ContactsExportResult exportContacts(
      final String format,
      final String scope,
      final String orgId,
      final String keyword,
      final MemberPageFetcher memberFetcher,
      final ExternalPageFetcher externalFetcher) {
    String fmt =
        format == null || format.isBlank() ? "csv" : format.trim().toLowerCase(Locale.ROOT);
    if (!SUPPORTED_FORMATS.contains(fmt)) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_EXPORT_FORMAT",
          "contacts.error.invalidExportFormat",
          "仅支持 csv 或 vcard 导出格式");
    }
    String normalizedScope =
        scope == null || scope.isBlank() ? "organization" : scope.trim().toLowerCase(Locale.ROOT);
    if (!SUPPORTED_SCOPES.contains(normalizedScope)) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_INVALID_EXPORT_SCOPE",
          "contacts.error.invalidExportScope",
          "仅支持 organization 或 external 导出范围");
    }

    if ("organization".equals(normalizedScope)) {
      List<ContactMemberView> members = collectOrganizationMembers(orgId, keyword, memberFetcher);
      return "csv".equals(fmt)
          ? buildOrganizationCsv(members)
          : buildOrganizationVcard(members);
    }

    List<ExternalContactView> externals = collectExternalContacts(keyword, externalFetcher);
    return "csv".equals(fmt) ? buildExternalCsv(externals) : buildExternalVcard(externals);
  }

  private static List<ContactMemberView> collectOrganizationMembers(
      final String orgId, final String keyword, final MemberPageFetcher memberFetcher) {
    List<ContactMemberView> all = new ArrayList<>();
    for (int page = 0; page < MAX_EXPORT_PAGES; page++) {
      PagedResult<ContactMemberView> batch =
          memberFetcher.fetch(orgId, true, keyword, false, page, EXPORT_PAGE_SIZE);
      all.addAll(batch.content());
      if (all.size() >= batch.totalElements() || batch.content().size() < EXPORT_PAGE_SIZE) {
        break;
      }
    }
    return all;
  }

  private static List<ExternalContactView> collectExternalContacts(
      final String keyword, final ExternalPageFetcher externalFetcher) {
    List<ExternalContactView> externals = new ArrayList<>();
    for (int page = 0; page < MAX_EXPORT_PAGES; page++) {
      PagedResult<ExternalContactView> batch =
          externalFetcher.fetch(keyword, null, null, false, page, EXPORT_PAGE_SIZE);
      externals.addAll(batch.content());
      if (externals.size() >= batch.totalElements()
          || batch.content().size() < EXPORT_PAGE_SIZE) {
        break;
      }
    }
    return externals;
  }

  private static ContactsExportResult buildOrganizationCsv(final List<ContactMemberView> members) {
    StringBuilder csv = new StringBuilder("\uFEFF");
    csv.append("姓名,工号,部门,岗位,手机号,邮箱,办公地点\r\n");
    for (ContactMemberView member : members) {
      csv.append(safeCsv(member.name())).append(',');
      csv.append(safeCsv(member.employeeNo())).append(',');
      csv.append(safeCsv(member.orgName())).append(',');
      csv.append(safeCsv(member.jobTitle())).append(',');
      csv.append(safeCsv(member.phoneVisible() ? member.phone() : "")).append(',');
      csv.append(safeCsv(member.emailVisible() ? member.email() : "")).append(',');
      csv.append(safeCsv(member.workLocation())).append("\r\n");
    }
    return new ContactsExportResult(
        "contacts-organization.csv", "text/csv; charset=UTF-8", csv.toString());
  }

  private static ContactsExportResult buildOrganizationVcard(
      final List<ContactMemberView> members) {
    StringBuilder vcf = new StringBuilder();
    for (ContactMemberView member : members) {
      vcf.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
      vcf.append("FN:").append(safeVcard(member.name())).append("\r\n");
      if (member.orgName() != null && !member.orgName().isBlank()) {
        vcf.append("ORG:").append(safeVcard(member.orgName())).append("\r\n");
      }
      if (member.jobTitle() != null && !member.jobTitle().isBlank()) {
        vcf.append("TITLE:").append(safeVcard(member.jobTitle())).append("\r\n");
      }
      if (member.phoneVisible()
          && member.phoneVisibility() == FieldVisibility.VISIBLE
          && member.phone() != null
          && !member.phone().isBlank()) {
        vcf.append("TEL;TYPE=WORK,VOICE:").append(safeVcard(member.phone())).append("\r\n");
      }
      if (member.emailVisible()
          && member.emailVisibility() == FieldVisibility.VISIBLE
          && member.email() != null
          && !member.email().isBlank()) {
        vcf.append("EMAIL;TYPE=WORK:").append(safeVcard(member.email())).append("\r\n");
      }
      vcf.append("END:VCARD\r\n");
    }
    return new ContactsExportResult(
        "contacts-organization.vcf", "text/vcard; charset=UTF-8", vcf.toString());
  }

  private static ContactsExportResult buildExternalCsv(
      final List<ExternalContactView> externals) {
    StringBuilder csv = new StringBuilder("\uFEFF");
    csv.append("姓名,公司,部门,职位,电话,邮箱,分组,地址,范围\r\n");
    for (ExternalContactView contact : externals) {
      csv.append(safeCsv(contact.name())).append(',');
      csv.append(safeCsv(contact.company())).append(',');
      csv.append(safeCsv(contact.department())).append(',');
      csv.append(safeCsv(contact.jobTitle())).append(',');
      csv.append(safeCsv(contact.phone())).append(',');
      csv.append(safeCsv(contact.email())).append(',');
      csv.append(safeCsv(contact.groupName())).append(',');
      csv.append(safeCsv(contact.address())).append(',');
      csv.append(safeCsv(contact.scopeType() == null ? "" : contact.scopeType().name()))
          .append("\r\n");
    }
    return new ContactsExportResult(
        "contacts-external.csv", "text/csv; charset=UTF-8", csv.toString());
  }

  private static ContactsExportResult buildExternalVcard(
      final List<ExternalContactView> externals) {
    StringBuilder vcf = new StringBuilder();
    for (ExternalContactView contact : externals) {
      vcf.append("BEGIN:VCARD\r\nVERSION:3.0\r\n");
      vcf.append("FN:").append(safeVcard(contact.name())).append("\r\n");
      if (contact.company() != null && !contact.company().isBlank()) {
        vcf.append("ORG:").append(safeVcard(contact.company())).append("\r\n");
      }
      if (contact.jobTitle() != null && !contact.jobTitle().isBlank()) {
        vcf.append("TITLE:").append(safeVcard(contact.jobTitle())).append("\r\n");
      }
      if (contact.phone() != null && !contact.phone().isBlank()) {
        vcf.append("TEL;TYPE=CELL:").append(safeVcard(contact.phone())).append("\r\n");
      }
      if (contact.email() != null && !contact.email().isBlank()) {
        vcf.append("EMAIL;TYPE=WORK:").append(safeVcard(contact.email())).append("\r\n");
      }
      vcf.append("END:VCARD\r\n");
    }
    return new ContactsExportResult(
        "contacts-external.vcf", "text/vcard; charset=UTF-8", vcf.toString());
  }

  static String safeCsv(final String raw) {
    if (raw == null || raw.isEmpty()) {
      return "";
    }
    String safe = raw;
    char first = safe.charAt(0);
    if (first == '='
        || first == '+'
        || first == '-'
        || first == '@'
        || first == '\t'
        || first == '\r') {
      safe = "'" + safe;
    }
    if (safe.indexOf(',') >= 0
        || safe.indexOf('"') >= 0
        || safe.indexOf('\n') >= 0
        || safe.indexOf('\r') >= 0) {
      return '"' + safe.replace("\"", "\"\"") + '"';
    }
    return safe;
  }

  static String safeVcard(final String raw) {
    if (raw == null || raw.isEmpty()) {
      return "";
    }
    StringBuilder out = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char ch = raw.charAt(i);
      if (ch == '\r' || ch == '\n' || Character.isISOControl(ch)) {
        out.append(' ');
      } else if (ch == '\\' || ch == ';' || ch == ',') {
        out.append('\\').append(ch);
      } else {
        out.append(ch);
      }
    }
    return out.toString().trim();
  }

  @FunctionalInterface
  interface MemberPageFetcher {
    PagedResult<ContactMemberView> fetch(
        String orgId,
        boolean includeSubOrgs,
        String keyword,
        boolean favoritesOnly,
        int page,
        int size);
  }

  @FunctionalInterface
  interface ExternalPageFetcher {
    PagedResult<ExternalContactView> fetch(
        String keyword,
        String groupName,
        ExternalContactScope scope,
        boolean favoritesOnly,
        int page,
        int size);
  }
}
