package org.simplepoint.plugin.rbac.tenant.api.vo;

/** Lightweight option view for work-calendar selectors and formula assistants. */
public record WorkCalendarOptionVo(
    String id, String code, String name, String weekendDays, boolean builtIn, boolean tenantOwned) {}
