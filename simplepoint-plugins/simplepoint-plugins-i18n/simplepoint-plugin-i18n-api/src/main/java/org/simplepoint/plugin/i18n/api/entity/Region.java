package org.simplepoint.plugin.i18n.api.entity;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Represents a region with various attributes.
 */
@Data
@Entity
@Table(name = "simpoint_i18n_regions")
@EqualsAndHashCode(callSuper = true)
@ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMaxSize = 1,
        argumentMinSize = 0,
        authority = "regions.create"
    ),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "regions.edit"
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
        authority = "regions.delete"
    )
})
@NoArgsConstructor
@AllArgsConstructor
@Tag(name = "区域对象", description = "用于管理系统中的区域")
@org.simplepoint.core.query.TableQuery({
    @org.simplepoint.core.query.QueryField("nameEnglish"),
    @org.simplepoint.core.query.QueryField("nameNative"),
    @org.simplepoint.core.query.QueryField("code"),
    @org.simplepoint.core.query.QueryField("countryCode"),
    @org.simplepoint.core.query.QueryField("level"),
    @org.simplepoint.core.query.QueryField("postalCode"),
    @org.simplepoint.core.query.QueryField("parentId")
})
public class Region extends BaseEntityImpl<String> {

  /**
   * The English name of the region.
   */
  @Order(1)
  @Schema(
      title = "i18n:regions.title.nameEnglish",
      description = "i18n:regions.description.nameEnglish",
      example = "Beijing",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  private String nameEnglish;

  /**
   * The native name of the region.
   */
  @Order(0)
  @Schema(
      title = "i18n:regions.title.nameNative",
      description = "i18n:regions.description.nameNative",
      example = "北京",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  private String nameNative;

  /**
   * The code of the region.
   */
  @Order(2)
  @Schema(
      title = "i18n:regions.title.code",
      description = "i18n:regions.description.code",
      example = "BJ",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      })
  private String code;

  /**
   * The country code of the region.
   */
  @Order(3)
  @Schema(
      title = "i18n:regions.title.countryCode",
      description = "i18n:regions.description.countryCode",
      example = "CN",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      })
  @Column(length = 32, nullable = false, unique = true)
  private String countryCode;

  /**
   * The level of the region (e.g., province, city).
   */
  @Order(5)
  @DictionaryField(I18nDictionaryCodes.REGION_LEVEL)
  @Schema(
      title = "i18n:regions.title.level",
      description = "i18n:regions.description.level",
      example = "province",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  private String level;

  /**
   * The postal code of the region.
   */
  @Order(6)
  @Schema(
      title = "i18n:regions.title.postalCode",
      description = "i18n:regions.description.postalCode",
      example = "110000",
      extensions = {
          @Extension(name = "x-ui", properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
          })
      }
  )
  private String postalCode;

  /**
   * The parent region identifier.
   */
  @Order(4)
  @Schema(
      title = "i18n:regions.title.parentId",
      description = "i18n:regions.description.parentId",
      example = "parent-region-id"
  )
  private String parentId;
}
