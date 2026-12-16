import {get, put} from '@simplepoint/shared/api/methods';
import {contextPath} from '@/services';

const base = `${contextPath}/system/accounts`;
export type SystemRole = 'SYSTEM_ADMIN' | 'SRE_OPS' | 'SECURITY_AUDITOR';

export interface SystemAccount {
  id: string;
  name?: string;
  email?: string;
  enabled: boolean;
  superAdmin: boolean;
  roles: SystemRole[];
  revision: number;
}

export interface SystemAccountCommand {
  roles: SystemRole[];
  revision?: number;
  reason: string;
  confirmationPassword: string;
  confirmationCode?: string;
}

export const fetchSystemAccountCapabilities = () =>
  get<{permissions: string[]; twoFactorEnabled: boolean}>(`${base}/capabilities`);

export const assignSystemIdentity = (id: string, command: SystemAccountCommand) =>
  put<SystemAccount>(`${base}/${encodeURIComponent(id)}/identity`, command);
