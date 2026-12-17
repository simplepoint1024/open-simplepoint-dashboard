package org.simplepoint.plugin.contacts.api;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactFavoriteItemView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberDetailView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberVisibilityCommand;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMyProfileView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactOrgNodeView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactProfileUpdateCommand;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsCapabilitiesView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactsExportResult;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactInput;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.FavoriteTargetType;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Domain contract for enterprise directory, privacy-aware member cards, and external contacts. */
public interface ContactsService {

  /** Returns server-derived contacts capabilities for the current authenticated workspace. */
  ContactsCapabilitiesView capabilities();

  /** Lists direct child organizations (or keyword-matched organizations) in the current tenant. */
  PagedResult<ContactOrgNodeView> tree(String parentId, String keyword, int page, int size);

  /** Lists active tenant members with optional department filter, keyword search, and paging. */
  PagedResult<ContactMemberView> members(
      String orgId, boolean includeSubOrgs, String keyword, boolean favoritesOnly, int page, int size);

  /** Queries active tenant members using the platform table query contract and privacy projection. */
  Page<ContactMemberView> queryMembersPage(
      String orgId, boolean includeSubOrgs, Map<String, String> filters, Pageable pageable);

  /** Returns the full contact card of one active tenant member with field privacy applied. */
  ContactMemberDetailView memberDetail(String userId);

  /** Returns the current user's tenant-scoped work profile and privacy preferences. */
  ContactMyProfileView myProfile();

  /** Updates the current user's tenant-scoped work profile and phone/email visibility policy. */
  ContactMyProfileView updateMyProfile(ContactProfileUpdateCommand command);

  /** Updates a target member's tenant-scoped work profile fields (administrator action). */
  ContactMemberDetailView updateMemberProfile(String userId, ContactProfileUpdateCommand command);

  /** Updates a member's phone/email privacy visibility policy (self or organization admin). */
  ContactMemberDetailView updateMemberVisibility(
      String userId, ContactMemberVisibilityCommand command);

  /** Exports visible organization or external contacts as formula-safe CSV or vCard 3.0. */
  ContactsExportResult exportContacts(String format, String scope, String orgId, String keyword);

  /** Lists accessible external/personal contacts with optional keyword, group, scope, and paging. */
  PagedResult<ExternalContactView> externalContacts(
      String keyword,
      String groupName,
      ExternalContactScope scope,
      boolean favoritesOnly,
      int page,
      int size);

  /** Queries accessible external/personal contacts using the platform table query contract. */
  Page<ExternalContactView> queryExternalPage(Map<String, String> filters, Pageable pageable);

  /** Returns distinct group tags currently used in accessible external/personal contacts. */
  List<String> externalGroups();

  /** Creates a new external or personal contact. */
  ExternalContactView createExternalContact(ExternalContactInput input);

  /** Updates an existing external or personal contact if authorized. */
  ExternalContactView updateExternalContact(String id, ExternalContactInput input);

  /** Soft-deletes an existing external or personal contact if authorized. */
  void deleteExternalContact(String id);

  /** Lists the current user's starred contacts across members and external contacts. */
  PagedResult<ContactFavoriteItemView> favorites(int page, int size);

  /** Queries the current user's starred contacts using the platform table query contract. */
  Page<ContactFavoriteItemView> queryFavoritesPage(Map<String, String> filters, Pageable pageable);

  /** Marks a member or external contact as favorite for the current user. */
  void addFavorite(FavoriteTargetType targetType, String targetId);

  /** Removes a favorite bookmark for the current user. */
  void removeFavorite(FavoriteTargetType targetType, String targetId);
}
