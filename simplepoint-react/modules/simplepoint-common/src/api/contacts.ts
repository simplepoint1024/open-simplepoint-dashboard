import {contextPath} from '@/services';
import {request, type QueryParams} from '@simplepoint/shared/api/client';
import {get, post, put} from '@simplepoint/shared/api/methods';
import type {RawPage} from '@simplepoint/shared/types/request';

export type FieldVisibility = 'VISIBLE' | 'MASKED' | 'HIDDEN';
export type ExternalContactScope = 'PERSONAL' | 'SHARED';
export type FavoriteTargetType = 'MEMBER' | 'EXTERNAL';

export interface ContactsCapabilities {
  scopeType: string;
  tenantId?: string | null;
  tenantName?: string | null;
  tenantType?: string | null;
  organizationDirectoryEnabled: boolean;
  externalContactsEnabled: boolean;
  sharedExternalContactsEnabled: boolean;
  canManageMemberProfiles: boolean;
  allowExportToDeviceContacts: boolean;
  currentUserId: string;
  currentUserOrgId?: string | null;
}

export interface ContactOrgNode {
  id: string;
  name: string;
  code: string;
  parentId?: string | null;
  type?: string | null;
  description?: string | null;
  sort?: number | null;
  leaderId?: string | null;
  leaderName?: string | null;
  directMemberCount: number;
  totalMemberCount: number;
  hasChildren: boolean;
}

export interface OrgPathItem {
  id: string;
  name: string;
}

export interface ContactMember {
  userId: string;
  name: string;
  nickname?: string | null;
  avatarUrl?: string | null;
  orgId?: string | null;
  orgName?: string | null;
  departmentLeader: boolean;
  jobTitle?: string | null;
  employeeNo?: string | null;
  workLocation?: string | null;
  phone?: string | null;
  phoneVisibility: FieldVisibility;
  phoneVisible: boolean;
  email?: string | null;
  emailVisibility: FieldVisibility;
  emailVisible: boolean;
  self: boolean;
  favorite: boolean;
  userType?: string | null;
}

export interface ContactMemberDetail extends ContactMember {
  orgPath: OrgPathItem[];
  departmentLeaderId?: string | null;
  departmentLeaderName?: string | null;
  canEditProfile: boolean;
}

export interface ContactMyProfile {
  userId: string;
  name: string;
  nickname?: string | null;
  avatarUrl?: string | null;
  orgId?: string | null;
  orgName?: string | null;
  accountPhone?: string | null;
  accountEmail?: string | null;
  jobTitle?: string | null;
  employeeNo?: string | null;
  workPhone?: string | null;
  workEmail?: string | null;
  workLocation?: string | null;
  phoneVisibility: FieldVisibility;
  emailVisibility: FieldVisibility;
}

export interface ContactProfileUpdateCommand {
  jobTitle?: string | null;
  employeeNo?: string | null;
  workPhone?: string | null;
  workEmail?: string | null;
  workLocation?: string | null;
  phoneVisibility?: FieldVisibility;
  emailVisibility?: FieldVisibility;
}

export interface ExternalContact {
  id: string;
  scopeType: ExternalContactScope;
  ownerUserId: string;
  name: string;
  company?: string | null;
  department?: string | null;
  jobTitle?: string | null;
  phone?: string | null;
  email?: string | null;
  groupName?: string | null;
  address?: string | null;
  remark?: string | null;
  favorite: boolean;
  editable: boolean;
  createdAt: string;
  updatedAt: string;
}

export interface ExternalContactInput {
  scopeType?: ExternalContactScope;
  name: string;
  company?: string | null;
  department?: string | null;
  jobTitle?: string | null;
  phone?: string | null;
  email?: string | null;
  groupName?: string | null;
  address?: string | null;
  remark?: string | null;
}

export interface ContactFavoriteItem {
  id?: string;
  targetType: FavoriteTargetType;
  targetId: string;
  name: string;
  subtitle?: string | null;
  avatarUrl?: string | null;
  phone?: string | null;
  phoneVisible: boolean;
  email?: string | null;
  emailVisible: boolean;
  favoritedAt: string;
}

export interface ContactsPage<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
}

const baseUrl = `${contextPath}/contacts`;

export const CONTACTS_MEMBERS_PAGE_URL = `${baseUrl}/members/page`;
export const CONTACTS_EXTERNAL_PAGE_URL = `${baseUrl}/external/page`;
export const CONTACTS_FAVORITES_PAGE_URL = `${baseUrl}/favorites/page`;

export const contactsApi = {
  capabilities: (signal?: AbortSignal) =>
    get<ContactsCapabilities>(`${baseUrl}/capabilities`, undefined, {signal}),

  tree: (params: {parentId?: string; keyword?: string; page?: number; size?: number}, signal?: AbortSignal) =>
    get<ContactsPage<ContactOrgNode>>(`${baseUrl}/tree`, params, {signal}),

  members: (
    params: {
      orgId?: string;
      includeSubOrgs?: boolean;
      keyword?: string;
      favoritesOnly?: boolean;
      page?: number;
      size?: number;
    },
    signal?: AbortSignal,
  ) => get<ContactsPage<ContactMember>>(`${baseUrl}/members`, params, {signal}),

  membersPage: (params: QueryParams, signal?: AbortSignal) =>
    get<RawPage<ContactMember>>(CONTACTS_MEMBERS_PAGE_URL, params, {signal}),

  memberDetail: (userId: string, signal?: AbortSignal) =>
    get<ContactMemberDetail>(`${baseUrl}/members/${encodeURIComponent(userId)}`, undefined, {signal}),

  myProfile: (signal?: AbortSignal) =>
    get<ContactMyProfile>(`${baseUrl}/me/profile`, undefined, {signal}),

  updateMyProfile: (payload: ContactProfileUpdateCommand, signal?: AbortSignal) =>
    put<ContactMyProfile>(`${baseUrl}/me/profile`, payload, {signal}),

  updateMemberProfile: (userId: string, payload: ContactProfileUpdateCommand, signal?: AbortSignal) =>
    put<ContactMemberDetail>(`${baseUrl}/members/${encodeURIComponent(userId)}/profile`, payload, {signal}),

  updateMemberVisibility: (
    userId: string,
    payload: {phoneVisibility?: FieldVisibility; emailVisibility?: FieldVisibility},
    signal?: AbortSignal,
  ) =>
    put<ContactMemberDetail>(
      `${baseUrl}/members/${encodeURIComponent(userId)}/visibility`,
      payload,
      {signal},
    ),

  downloadExport: (
    params: {format: 'csv' | 'vcard'; scope: 'organization' | 'external'; orgId?: string; keyword?: string},
    signal?: AbortSignal,
  ) =>
    request<Blob>(`${baseUrl}/export`, {
      method: 'GET',
      params,
      responseType: 'blob',
      signal,
    }),

  externalContacts: (
    params: {
      keyword?: string;
      groupName?: string;
      scope?: ExternalContactScope;
      favoritesOnly?: boolean;
      page?: number;
      size?: number;
    },
    signal?: AbortSignal,
  ) => get<ContactsPage<ExternalContact>>(`${baseUrl}/external`, params, {signal}),

  externalGroups: (signal?: AbortSignal) =>
    get<string[]>(`${baseUrl}/external/groups`, undefined, {signal}),

  createExternalContact: (payload: ExternalContactInput, signal?: AbortSignal) =>
    post<ExternalContact>(`${baseUrl}/external`, payload, {signal}),

  updateExternalContact: (id: string, payload: ExternalContactInput, signal?: AbortSignal) =>
    put<ExternalContact>(`${baseUrl}/external/${encodeURIComponent(id)}`, payload, {signal}),

  deleteExternalContact: (id: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/external/${encodeURIComponent(id)}`, {method: 'DELETE', signal}),

  favorites: (params: {page?: number; size?: number}, signal?: AbortSignal) =>
    get<ContactsPage<ContactFavoriteItem>>(`${baseUrl}/favorites`, params, {signal}),

  addFavorite: (targetType: FavoriteTargetType, targetId: string, signal?: AbortSignal) =>
    put<void>(`${baseUrl}/favorites/${targetType}/${encodeURIComponent(targetId)}`, {}, {signal}),

  removeFavorite: (targetType: FavoriteTargetType, targetId: string, signal?: AbortSignal) =>
    request<void>(`${baseUrl}/favorites/${targetType}/${encodeURIComponent(targetId)}`, {
      method: 'DELETE',
      signal,
    }),
};
