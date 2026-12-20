package org.simplepoint.plugin.content.service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.content.api.entity.ContentAnnouncementEntity;
import org.simplepoint.plugin.content.api.entity.ContentNewsEntity;
import org.simplepoint.plugin.content.api.entity.ContentPolicyEntity;
import org.simplepoint.plugin.content.api.service.ContentAiToolPort;
import org.simplepoint.plugin.content.repository.ContentAnnouncementRepository;
import org.simplepoint.plugin.content.repository.ContentNewsRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRepository;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cross-service AI tool provider for announcements, effective policies, and enterprise news. */
@Service
@RemoteProvider
public class ContentAiToolPortImpl implements ContentAiToolPort {

  private final ContentAnnouncementRepository announcementRepository;
  private final ContentPolicyRepository policyRepository;
  private final ContentNewsRepository newsRepository;

  /** Creates the AI tool port backed by announcement, policy, and news repositories. */
  public ContentAiToolPortImpl(
      final ContentAnnouncementRepository announcementRepository,
      final ContentPolicyRepository policyRepository,
      final ContentNewsRepository newsRepository) {
    this.announcementRepository = announcementRepository;
    this.policyRepository = policyRepository;
    this.newsRepository = newsRepository;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Map<String, Object>> searchAnnouncements(
      final @Nullable String tenantId,
      final @Nullable String userId,
      final @Nullable String keyword,
      final int limit) {
    int safeLimit = Math.max(1, Math.min(20, limit));
    Instant now = Instant.now();
    String needle = normalizeNeedle(keyword);
    List<ContentAnnouncementEntity> items =
        announcementRepository.findPublishedForScope(trimToNull(tenantId), PageRequest.of(0, 60));
    return items.stream()
        .filter(a -> a.getExpireAt() == null || a.getExpireAt().isAfter(now))
        .filter(a -> matchesKeyword(needle, a.getTitle(), a.getSummary(), a.getContentMarkdown(), a.getCode()))
        .limit(safeLimit)
        .map(
            a -> {
              Map<String, Object> row = new LinkedHashMap<>();
              row.put("id", a.getId());
              row.put("code", a.getCode());
              row.put("title", a.getTitle());
              row.put("category", a.getCategory());
              row.put("priority", a.getPriority());
              row.put("pinned", a.isPinned());
              row.put("requireAck", a.isRequireAck());
              row.put("summary", a.getSummary());
              row.put("excerpt", excerpt(a.getContentMarkdown(), 600));
              row.put("publishedByName", a.getPublishedByName());
              row.put("publishAt", a.getPublishAt());
              row.put("linkUrl", "/content/announcements?id=" + a.getId());
              return row;
            })
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<Map<String, Object>> searchEffectivePolicies(
      final @Nullable String tenantId,
      final @Nullable String userId,
      final @Nullable String keyword,
      final @Nullable String category,
      final int limit) {
    int safeLimit = Math.max(1, Math.min(20, limit));
    String needle = normalizeNeedle(keyword);
    List<ContentPolicyEntity> items =
        policyRepository.findEffectiveForScope(trimToNull(tenantId), PageRequest.of(0, 80));
    return items.stream()
        .filter(
            p ->
                category == null
                    || category.isBlank()
                    || category.equalsIgnoreCase(p.getCategory()))
        .filter(
            p ->
                matchesKeyword(
                    needle,
                    p.getDocumentNumber(),
                    p.getTitle(),
                    p.getSummary(),
                    p.getContentMarkdown()))
        .limit(safeLimit)
        .map(
            p -> {
              Map<String, Object> row = new LinkedHashMap<>();
              row.put("id", p.getId());
              row.put("documentNumber", p.getDocumentNumber());
              row.put("title", p.getTitle());
              row.put("versionLabel", p.getVersionLabel());
              row.put("category", p.getCategory());
              row.put("issuingDepartmentName", p.getIssuingDepartmentName());
              row.put("effectiveDate", p.getEffectiveDate());
              row.put("requireAck", p.isRequireAck());
              row.put("summary", p.getSummary());
              row.put("contentExcerpt", excerpt(p.getContentMarkdown(), 1500));
              row.put("linkUrl", "/content/policies?id=" + p.getId());
              return row;
            })
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<Map<String, Object>> searchNews(
      final @Nullable String tenantId,
      final @Nullable String keyword,
      final @Nullable String channel,
      final int limit) {
    int safeLimit = Math.max(1, Math.min(20, limit));
    String needle = normalizeNeedle(keyword);
    List<ContentNewsEntity> items =
        newsRepository.findPublishedForScope(trimToNull(tenantId), PageRequest.of(0, 60));
    return items.stream()
        .filter(
            n ->
                channel == null
                    || channel.isBlank()
                    || channel.equalsIgnoreCase(n.getChannel()))
        .filter(n -> matchesKeyword(needle, n.getTitle(), n.getSummary(), n.getContentMarkdown()))
        .limit(safeLimit)
        .map(
            n -> {
              Map<String, Object> row = new LinkedHashMap<>();
              row.put("id", n.getId());
              row.put("title", n.getTitle());
              row.put("channel", n.getChannel());
              row.put("headline", n.isHeadline());
              row.put("authorName", n.getAuthorName());
              row.put("summary", n.getSummary());
              row.put("excerpt", excerpt(n.getContentMarkdown(), 600));
              row.put("publishAt", n.getPublishAt());
              row.put("linkUrl", "/content/news?id=" + n.getId());
              return row;
            })
        .toList();
  }

  private static String normalizeNeedle(final @Nullable String value) {
    return value == null || value.isBlank() ? "" : value.trim().toLowerCase(Locale.ROOT);
  }

  private static boolean matchesKeyword(final String needle, final String... fields) {
    if (needle.isEmpty()) {
      return true;
    }
    StringBuilder combined = new StringBuilder();
    for (String field : fields) {
      if (field != null && !field.isBlank()) {
        String lower = field.toLowerCase(Locale.ROOT);
        if (lower.contains(needle)) {
          return true;
        }
        combined.append(lower).append(' ');
      }
    }
    String haystack = combined.toString();
    if (haystack.isEmpty()) {
      return false;
    }
    // Support multi-term queries (e.g. "差旅 住宿 报销"): match if at least half (min 1) of meaningful tokens appear.
    String[] tokens = needle.split("[\\s,，、;；]+");
    if (tokens.length > 1) {
      int total = 0;
      int hits = 0;
      for (String token : tokens) {
        if (token.length() < 2) {
          continue;
        }
        total++;
        if (haystack.contains(token)) {
          hits++;
        }
      }
      if (total > 0 && hits >= Math.max(1, (total + 1) / 2)) {
        return true;
      }
    }
    // Support compound CJK phrases without spaces (e.g. "差旅报销" matching "差旅与费用报销管理办法").
    if (needle.length() >= 4 && needle.length() <= 10 && tokens.length == 1 && isMostlyCjk(needle)) {
      int pairs = needle.length() / 2;
      int matchedPairs = 0;
      for (int i = 0; i + 2 <= needle.length(); i += 2) {
        String bigram = needle.substring(i, i + 2);
        if (haystack.contains(bigram)) {
          matchedPairs++;
        }
      }
      return matchedPairs >= pairs;
    }
    return false;
  }

  private static boolean isMostlyCjk(final String text) {
    int cjk = 0;
    for (int i = 0; i < text.length(); i++) {
      Character.UnicodeBlock block = Character.UnicodeBlock.of(text.charAt(i));
      if (block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
          || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A) {
        cjk++;
      }
    }
    return cjk * 2 >= text.length();
  }

  private static String excerpt(final @Nullable String text, final int maxLen) {
    if (text == null) {
      return "";
    }
    return text.length() <= maxLen ? text : text.substring(0, maxLen) + "...";
  }

  private static @Nullable String trimToNull(final @Nullable String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
