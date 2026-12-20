import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';
import type React from 'react';
import type {ReactNode} from 'react';

export const PORTAL_CONTRACT_VERSION = 'portal.v1';
export const MAX_PORTAL_WIDGETS = 32;
export const FALLBACK_PORTAL_ID = '__platform_default__';

export type PortalStatus = 'DRAFT' | 'PUBLISHED' | 'ARCHIVED';
export type AudienceScope = 'ALL' | 'TARGETED';
export type ClientType = 'WEB' | 'MOBILE';
export type MobileDisplayMode = 'FULL' | 'COMPACT';
export type WidgetCategory =
  | 'COLLABORATION'
  | 'ANALYTICS'
  | 'LOWCODE'
  | 'CONTENT'
  | 'GOVERNANCE'
  | 'INFRASTRUCTURE'
  | 'EXTENSION';
export type AuthorityMatch = 'ALL' | 'ANY';

export interface PortalAudience {
  scope: AudienceScope;
  roleAuthorities: string[];
  departmentIds: string[];
  includeSubDepartments: boolean;
}

export interface PortalLayoutConfig {
  columns: number;
  rowHeight: number;
  gap: number;
}

export interface WidgetLayoutSpec {
  span: number;
  minHeight?: number | null;
  order: number;
}

export interface WidgetMobileSpec {
  visible: boolean;
  order: number;
  mode: MobileDisplayMode;
}

export interface PortalWidgetVisibility {
  roleAuthorities: string[];
  departmentIds: string[];
  includeSubDepartments: boolean;
  effectiveFrom?: string | null;
  effectiveTo?: string | null;
}

export interface PortalWidgetInstance {
  instanceId: string;
  widgetType: string;
  widgetVersion?: string;
  title: string;
  titleLocalization?: LocalizedText | null;
  subtitle?: string | null;
  subtitleLocalization?: LocalizedText | null;
  layout: WidgetLayoutSpec;
  mobile: WidgetMobileSpec;
  locked: boolean;
  config: Record<string, unknown>;
  visibility?: PortalWidgetVisibility | null;
  refreshIntervalSeconds?: number | null;
}

export interface PortalDocument {
  contractVersion: string;
  layout: PortalLayoutConfig;
  widgets: PortalWidgetInstance[];
}

export type PortalScopeType = 'SYSTEM' | 'PLATFORM' | 'TENANT' | 'PERSONAL';

export interface PortalCapabilitiesView {
  scopeType: PortalScopeType;
  runtimeView: boolean;
  runtimeSwitch: boolean;
  runtimeCustomize: boolean;
  runtimeReset: boolean;
  manageView: boolean;
  manageCreate: boolean;
  manageEdit: boolean;
  managePublish: boolean;
  manageArchive: boolean;
  manageDelete: boolean;
  manageDuplicate: boolean;
  managePreview: boolean;
  manageRevisions: boolean;
  manageNavigation: boolean;
}

export interface PortalWidgetDefinition {
  widgetType: string;
  version: string;
  category: WidgetCategory;
  title: string;
  titleLocalization?: LocalizedText | null;
  description?: string | null;
  descriptionLocalization?: LocalizedText | null;
  icon?: string | null;
  defaultLayout: WidgetLayoutSpec;
  defaultMobile: WidgetMobileSpec;
  configSchema?: Record<string, unknown>;
  defaultConfig?: Record<string, unknown>;
  requiredAuthorities: string[];
  authorityMatch?: AuthorityMatch;
  pluginId?: string | null;
  dataEndpoint?: string | null;
  defaultRefreshIntervalSeconds?: number | null;
  remoteComponent?: string | null;
  supportedClients: ClientType[];
  supportedScopes?: PortalScopeType[];
  configurable: boolean;
  allowMultiple: boolean;
  builtin: boolean;
}

export interface PortalDefinitionView {
  id: string;
  tenantId: string;
  scopeType?: PortalScopeType;
  code: string;
  name: string;
  nameLocalization?: LocalizedText | null;
  description?: string | null;
  descriptionLocalization?: LocalizedText | null;
  icon?: string | null;
  priority: number;
  status: PortalStatus;
  audience: PortalAudience;
  draftDocument: PortalDocument;
  publishedDocument?: PortalDocument | null;
  publishedVersion?: number | null;
  publishedAt?: string | null;
  publishedBy?: string | null;
  allowUserCustomization: boolean;
  showInHomeSwitcher?: boolean;
  resourceId?: string | null;
  resourceCode?: string | null;
  managedKey?: string | null;
  navDirectoryId?: string | null;
  effectiveFrom?: string | null;
  effectiveTo?: string | null;
  version?: number | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  createdBy?: string | null;
  updatedBy?: string | null;
}

export interface PortalSummaryView {
  id: string;
  scopeType?: PortalScopeType;
  code: string;
  name: string;
  nameLocalization?: LocalizedText | null;
  description?: string | null;
  descriptionLocalization?: LocalizedText | null;
  icon?: string | null;
  priority: number;
  status: PortalStatus;
  audience: PortalAudience;
  publishedVersion?: number | null;
  publishedAt?: string | null;
  allowUserCustomization: boolean;
  showInHomeSwitcher?: boolean;
  resourceId?: string | null;
  resourceCode?: string | null;
  navDirectoryId?: string | null;
  effectiveFrom?: string | null;
  effectiveTo?: string | null;
  widgetCount: number;
  version?: number | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface PortalSwitchOptionView {
  id: string;
  code: string;
  name: string;
  nameLocalization?: LocalizedText | null;
  description?: string | null;
  descriptionLocalization?: LocalizedText | null;
  icon?: string | null;
  priority: number;
  systemDefault: boolean;
  allowUserCustomization: boolean;
  scopeType?: PortalScopeType;
  resourceCode?: string | null;
  showInHomeSwitcher?: boolean;
}

export interface PortalPersonalOverlayView {
  portalId: string;
  hiddenInstanceIds: string[];
  widgetOrder: string[];
  widgetSpans: Record<string, number>;
  mobileHiddenInstanceIds: string[];
  mobileWidgetOrder: string[];
  widgetConfigOverrides: Record<string, Record<string, unknown>>;
  version?: number | null;
  updatedAt?: string | null;
}

export interface SavePersonalOverlayCommand {
  hiddenInstanceIds?: string[];
  widgetOrder?: string[];
  widgetSpans?: Record<string, number>;
  mobileHiddenInstanceIds?: string[];
  mobileWidgetOrder?: string[];
  widgetConfigOverrides?: Record<string, Record<string, unknown>>;
}

export interface ActivePortalBundleView {
  activePortal: PortalSwitchOptionView;
  availablePortals: PortalSwitchOptionView[];
  baseDocument: PortalDocument;
  effectiveDocument: PortalDocument;
  personalOverlay: PortalPersonalOverlayView;
  canCustomize: boolean;
  canManage: boolean;
  fallback: boolean;
  widgetCatalog: PortalWidgetDefinition[];
  capabilities?: PortalCapabilitiesView;
}

export interface PortalAudienceOrgOptionView {
  id: string;
  name: string;
  code?: string | null;
  parentId?: string | null;
  sort?: number | null;
}

export interface CreatePortalCommand {
  code: string;
  name: string;
  nameLocalization?: LocalizedText | null;
  description?: string | null;
  descriptionLocalization?: LocalizedText | null;
  icon?: string | null;
  priority?: number;
  audience?: PortalAudience;
  draftDocument?: PortalDocument;
  allowUserCustomization?: boolean;
  showInHomeSwitcher?: boolean;
  navDirectoryId?: string | null;
  effectiveFrom?: string | null;
  effectiveTo?: string | null;
}

export interface UpdatePortalCommand extends Partial<CreatePortalCommand> {
  clearEffectiveWindow?: boolean;
  version?: number | null;
}

export interface PortalRevisionView {
  id: string;
  portalId: string;
  revisionNumber: number;
  summary?: string | null;
  priority: number;
  allowUserCustomization: boolean;
  audience: PortalAudience;
  document: PortalDocument;
  effectiveFrom?: string | null;
  effectiveTo?: string | null;
  widgetCount: number;
  createdAt?: string | null;
  createdBy?: string | null;
}

export interface PortalPreviewCommand {
  roleAuthorities?: string[];
  departmentId?: string | null;
  clientType?: ClientType;
  useDraft?: boolean;
}

export interface PortalPreviewWidgetDiagnostic {
  instanceId: string;
  widgetType: string;
  title: string;
  visible: boolean;
  reasonCode: string;
  reasonMessage: string;
}

export interface PortalPreviewResultView {
  portalId: string;
  portalEligible: boolean;
  ineligibleReason?: string | null;
  resolvedDocument: PortalDocument;
  diagnostics: PortalPreviewWidgetDiagnostic[];
}

export interface PortalTemplateView {
  templateId: string;
  suggestedCode: string;
  name: string;
  nameLocalization?: LocalizedText | null;
  description?: string | null;
  descriptionLocalization?: LocalizedText | null;
  icon?: string | null;
  scenarioTag?: string | null;
  scenarioTagLocalization?: LocalizedText | null;
  suggestedPriority: number;
  document: PortalDocument;
  scopeType?: PortalScopeType;
}

export interface PortalNavDirectoryView {
  id: string;
  parentId?: string | null;
  code: string;
  name: string;
  nameLocalization?: LocalizedText | null;
  icon?: string | null;
  sortOrder: number;
}

export interface PortalNavPlacementView {
  portalId: string;
  portalCode: string;
  portalName: string;
  portalNameLocalization?: LocalizedText | null;
  status: string;
  resourceCode?: string | null;
  directoryId?: string | null;
  sortOrder: number;
  showInHomeSwitcher: boolean;
}

export interface PortalNavigationView {
  rootName: string;
  rootNameLocalization?: LocalizedText | null;
  rootIcon?: string | null;
  tenantParentCode?: string | null;
  navigationRevision: number;
  directories: PortalNavDirectoryView[];
  placements: PortalNavPlacementView[];
}

export interface PortalNavPlacementItem {
  portalId: string;
  directoryId?: string | null;
  sortOrder?: number | null;
}

export interface SavePortalNavigationCommand {
  rootName: string;
  rootNameLocalization?: LocalizedText | null;
  rootIcon?: string | null;
  tenantParentCode?: string | null;
  directories: PortalNavDirectoryView[];
  placements: PortalNavPlacementItem[];
}

export interface PortalParentDirectoryOption {
  id: string;
  code: string;
  name: string;
  nameLocalization?: LocalizedText | null;
}

export interface PortalParentDirectoryPage {
  content: PortalParentDirectoryOption[];
  totalElements: number;
}

export interface PortalPresetFilterItem {
  field: string;
  operator?: string;
  value?: string;
}

export interface PortalQuickCreateItem {
  id?: string;
  applicationId: string;
  pageId: string;
  label?: string;
  icon?: string;
  tone?: string;
}

export interface PortalTabItem {
  tabId: string;
  title: string;
  titleLocalization?: LocalizedText | null;
  icon?: string;
  widgetType: string;
  config?: Record<string, unknown>;
}

export interface PortalBannerSlide {
  slideId: string;
  title: string;
  titleLocalization?: LocalizedText | null;
  subtitle?: string;
  subtitleLocalization?: LocalizedText | null;
  badge?: string;
  imageUrl?: string;
  linkUrl?: string;
  tone?: string;
  effectiveFrom?: string | null;
  effectiveTo?: string | null;
}

export interface PortalFeaturedDocItem {
  docId: string;
  objectId?: string;
  title: string;
  titleLocalization?: LocalizedText | null;
  category?: string;
  description?: string;
  fileName?: string;
  fileSize?: number;
  url?: string;
}

export interface PortalPagedResult<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasNext: boolean;
}

export interface PortalRouteItem {
  path: string;
  label?: string;
  title?: string;
  icon?: string;
  component?: string;
  nameLocalization?: LocalizedText | null;
}

export interface PortalWidgetContext {
  locale: string;
  t: (key: string, fallback?: string, vars?: Record<string, string | number>) => string;
  tenantId?: string | null;
  workspaceName?: string;
  userDisplayName?: string;
  designMode: boolean;
  customizeMode: boolean;
  navigate: (path: string) => void;
  routes: PortalRouteItem[];
  remoteRegistryKey?: string;
  onOpenSearch?: () => void;
  onOpenNotifications?: () => void;
  onOpenHomePreferences?: () => void;
  hostSlots?: Record<string, (props: PortalWidgetRendererProps) => ReactNode>;
  loadRemoteWidget?: (spec: string) => Promise<{default: React.ComponentType<PortalWidgetRendererProps>} | null>;
}

export interface PortalWidgetRendererProps {
  instance: PortalWidgetInstance;
  definition?: PortalWidgetDefinition;
  context: PortalWidgetContext;
}

export interface PortalQuickLinkItem {
  id?: string;
  title: string;
  subtitle?: string;
  url: string;
  icon?: string;
  openInNewTab?: boolean;
}
