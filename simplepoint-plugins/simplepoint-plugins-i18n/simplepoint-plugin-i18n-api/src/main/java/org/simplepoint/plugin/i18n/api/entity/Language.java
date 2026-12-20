package org.simplepoint.plugin.i18n.api.entity;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.base.entity.impl.BaseEntityImpl;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.plugin.i18n.api.constants.I18nDictionaryCodes;
import org.springframework.core.annotation.Order;

/**
 * Represents a language with various attributes.
 */
@Data
@Entity
@Table(name = "simpoint_i18n_languages")
@EqualsAndHashCode(callSuper = true)
@ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMaxSize = 1,
        argumentMinSize = 0,
        authority = "languages.create"
    ),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "languages.edit"
    ),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 10,
        danger = true,
        authority = "languages.delete"
    )
})
@NoArgsConstructor
@AllArgsConstructor
@Tag(name = "语言对象", description = "用于管理系统中的语言")
@org.simplepoint.core.query.TableQuery({
    @org.simplepoint.core.query.QueryField("nameEnglish"),
    @org.simplepoint.core.query.QueryField("nameNative"),
    @org.simplepoint.core.query.QueryField("code"),
    @org.simplepoint.core.query.QueryField("locale"),
    @org.simplepoint.core.query.QueryField("textDirection"),
    @org.simplepoint.core.query.QueryField("dateFormat"),
    @org.simplepoint.core.query.QueryField("enabled"),
    @org.simplepoint.core.query.QueryField("description")
})
public class Language extends BaseEntityImpl<String> {

  /**
   * The English name of the language (e.g., "Chinese", "French").
   */
  @Order(1)
  @Schema(
      title = "i18n:languages.title.nameEnglish",
      description = "i18n:languages.description.nameEnglish",
      example = "Chinese",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  private String nameEnglish;

  /**
   * The native name of the language (e.g., "中文" for Chinese, "Français" for French).
   */
  @Order(0)
  @Schema(
      title = "i18n:languages.title.nameNative",
      description = "i18n:languages.description.nameNative",
      example = "中文",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  private String nameNative;


  /**
   * The language code ISO 639-1 (e.g., "en", "fr", "zh").
   */
  @Order(2)
  @Schema(
      title = "i18n:languages.title.code",
      description = "i18n:languages.description.code",
      example = "CN",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      })
  private String code;

  /**
   * The locale associated with the language (e.g., "zh-CN", "en_US", "fr_FR").
   */
  @Schema(
      title = "i18n:languages.title.locale",
      description = "i18n:languages.description.locale",
      example = "zh-CN",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  @Order(3)
  private String locale;

  /**
   * The text direction of the language (e.g., "LTR" for left-to-right, "RTL" for right-to-left).
   */
  @DictionaryField(I18nDictionaryCodes.LANGUAGE_DIRECTION)
  @Schema(
      title = "i18n:languages.title.textDirection",
      description = "i18n:languages.description.textDirection",
      example = "LTR",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  @Order(4)
  private String textDirection;

  @Schema(
      title = "i18n:languages.title.dateFormat",
      description = "i18n:languages.description.dateFormat",
      example = "yyyy-MM-dd",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  @Order(5)
  private String dateFormat;

  /**
   * Indicates whether the language is enabled.
   */
  @Schema(
      title = "i18n:languages.title.enabled",
      description = "i18n:languages.description.enabled",
      example = "true",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  @Order(6)
  @Column
  private Boolean enabled;

  /**
   * Additional description or notes about the language.
   */
  @Schema(
      title = "i18n:languages.title.description",
      description = "i18n:languages.description.description",
      example = "This language is used for the Chinese locale.",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  @Order(7)
  @Column
  private String description;

  /**
   * Pre-insert lifecycle callback to set default values.
   * Ensures that the 'enabled' field is set to true if it is null before persisting.
   */
  @PrePersist
  public void preInsert() {
    if (enabled == null) {
      enabled = true;
    }
  }

}
