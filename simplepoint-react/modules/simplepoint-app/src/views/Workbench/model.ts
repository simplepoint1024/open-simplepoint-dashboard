import type {LocalizedText} from '@simplepoint/shared/i18n/localizedText';

export type ApplicationSummary = {
  id: string;
  name: string;
  nameLocalization?: LocalizedText;
  description?: string;
  status: 'DRAFT' | 'PUBLISHED' | 'OFFLINING' | 'OFFLINE' | 'DELETING';
  mainPageName: string;
  mainPageNameLocalization?: LocalizedText;
  attachedPageCount: number;
  updatedAt: string;
};

export type ApplicationPage = {
  id: string;
  name: string;
  nameLocalization?: LocalizedText;
  kind: 'MAIN' | 'ATTACHED';
  status: 'DRAFT' | 'PUBLISHED' | 'OFFLINING' | 'OFFLINE';
  sortOrder: number;
  resourceRegistered: boolean;
  canOpen: boolean;
  runtimePath?: string;
  formId?: string;
  updatedAt: string;
};

export type ApplicationDetail = {application: ApplicationSummary; pages: ApplicationPage[]};

export type Permissions = {
  canCreateApplication: boolean; canAddPage: boolean; canDesignForm: boolean;
  canDeleteApplication: boolean; canDeletePage: boolean; canManageForms: boolean;
  canExportApplication?: boolean; canImportApplication?: boolean;
};

export const applicationsUrl = '/app/applications';

export const draftPage = (page: ApplicationPage) => page.kind === 'ATTACHED' && page.status === 'DRAFT'
  && !page.resourceRegistered && !page.formId && !!page.updatedAt;
