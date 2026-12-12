package org.simplepoint.plugin.rbac.tenant.api.entity;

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
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.base.entity.impl.BaseEntityImpl;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.springframework.core.annotation.Order;

/** Represents a configurable platform template or tenant-scoped work calendar. */
@Data
@Entity
@Table(name = "simpoint_saas_work_calendars")
@EqualsAndHashCode(callSuper = true)
@ButtonDeclarations({
  @ButtonDeclaration(
      title = PublicButtonKeys.ADD_TITLE,
      key = PublicButtonKeys.ADD_KEY,
      icon = Icons.PLUS_CIRCLE,
      sort = 0,
      argumentMaxSize = 1,
      argumentMinSize = 0,
      authority = "work-calendars.create"),
  @ButtonDeclaration(
      title = PublicButtonKeys.EDIT_TITLE,
      key = PublicButtonKeys.EDIT_KEY,
      color = "orange",
      icon = Icons.EDIT,
      sort = 1,
      argumentMinSize = 1,
      argumentMaxSize = 1,
      authority = "work-calendars.edit"),
  @ButtonDeclaration(
      title = PublicButtonKeys.DELETE_TITLE,
      key = PublicButtonKeys.DELETE_KEY,
      color = "danger",
      icon = Icons.MINUS_CIRCLE,
      sort = 2,
      argumentMinSize = 1,
      argumentMaxSize = 10,
      danger = true,
      authority = "work-calendars.delete"),
  @ButtonDeclaration(
      title = "i18n:workCalendars.button.configDays",
      key = "config.days",
      color = "orange",
      icon = Icons.SAFETY_OUTLINED,
      sort = 3,
      argumentMinSize = 1,
      argumentMaxSize = 1,
      authority = "work-calendars.config.days"),
  @ButtonDeclaration(
      title = "i18n:workCalendars.button.copyToTenant",
      key = "copy.tenant",
      color = "blue",
      icon = Icons.PLUS_CIRCLE,
      sort = 4,
      argumentMinSize = 1,
      argumentMaxSize = 1,
      authority = "work-calendars.create")
})
@NoArgsConstructor
@AllArgsConstructor
@Tag(name = "工作日历", description = "用于管理平台及组织工作日历与法定节假日调休安排")
@Schema(title = "工作日历", description = "用于管理平台及组织工作日历与法定节假日调休安排")
@org.simplepoint.core.query.TableQuery({
  @org.simplepoint.core.query.QueryField("name"),
  @org.simplepoint.core.query.QueryField("code"),
  @org.simplepoint.core.query.QueryField("weekendDays"),
  @org.simplepoint.core.query.QueryField("description"),
  @org.simplepoint.core.query.QueryField("builtIn"),
  @org.simplepoint.core.query.QueryField("enabled"),
  @org.simplepoint.core.query.QueryField("sort"),
  @org.simplepoint.core.query.QueryField("createdAt"),
  @org.simplepoint.core.query.QueryField("updatedAt")
})
public class WorkCalendarEntity extends BaseEntityImpl<String> {

  @Schema(hidden = true)
  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Order(0)
  @Schema(
      title = "i18n:workCalendars.title.code",
      description = "i18n:workCalendars.description.code",
      example = "CN_LEGAL",
      maxLength = 64,
      minLength = 1,
      extensions = {
        @Extension(
            name = "x-ui",
            properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
            })
      })
  @Column(length = 64, nullable = false)
  @jakarta.validation.constraints.NotBlank
  private String code;

  @Order(1)
  @Schema(
      title = "i18n:workCalendars.title.name",
      description = "i18n:workCalendars.description.name",
      example = "中国法定工作日历",
      maxLength = 128,
      minLength = 1,
      extensions = {
        @Extension(
            name = "x-ui",
            properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
            })
      })
  @Column(length = 128, nullable = false)
  @jakarta.validation.constraints.NotBlank
  private String name;

  @Order(2)
  @Schema(
      title = "i18n:workCalendars.title.weekendDays",
      description = "i18n:workCalendars.description.weekendDays",
      example = "SATURDAY,SUNDAY",
      maxLength = 64,
      extensions = {
        @Extension(
            name = "x-ui",
            properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
            })
      })
  @Column(name = "weekend_days", length = 64, nullable = false)
  private String weekendDays;

  @Order(3)
  @Schema(
      title = "i18n:workCalendars.title.builtIn",
      description = "i18n:workCalendars.description.builtIn",
      accessMode = Schema.AccessMode.READ_ONLY,
      extensions = {
        @Extension(
            name = "x-ui",
            properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
            })
      })
  @Column(name = "built_in", nullable = false)
  private Boolean builtIn;

  @Order(4)
  @Schema(
      title = "i18n:workCalendars.title.enabled",
      description = "i18n:workCalendars.description.enabled",
      example = "true",
      extensions = {
        @Extension(
            name = "x-ui",
            properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
            })
      })
  @Column(nullable = false)
  private Boolean enabled;

  @Order(5)
  @Schema(
      title = "i18n:workCalendars.title.sort",
      description = "i18n:workCalendars.description.sort",
      example = "0",
      extensions = {
        @Extension(
            name = "x-ui",
            properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
            })
      })
  private Integer sort;

  @Order(6)
  @Schema(
      title = "i18n:workCalendars.title.description",
      description = "i18n:workCalendars.description.description",
      maxLength = 512,
      extensions = {
        @Extension(
            name = "x-ui",
            properties = {
              @ExtensionProperty(name = "x-list-visible", value = "true"),
            })
      })
  @Column(length = 512)
  private String description;
}
