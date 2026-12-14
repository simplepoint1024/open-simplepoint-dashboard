import {useQuery} from '@tanstack/react-query';
import {request} from '@simplepoint/shared/api/client';
import {get} from '@simplepoint/shared/api/methods';

export type OnlineDeviceSession = {
  id: string;
  sessionType: 'OAUTH2' | 'BROWSER' | string;
  clientType: 'ANDROID' | 'IOS' | 'WEB' | 'CLIENT' | string;
  clientId?: string | null;
  deviceName?: string | null;
  osName?: string | null;
  appVersion?: string | null;
  ipAddress?: string | null;
  createdAt?: string | null;
  lastActiveAt?: string | null;
  expiresAt?: string | null;
  current: boolean;
};

export type RevokeOtherSessionsResult = {
  revokedCount: number;
};

export function useOnlineSessions(enabled: boolean) {
  return useQuery({
    queryKey: ['account-online-sessions'],
    queryFn: ({signal}) => get<OnlineDeviceSession[]>('/common/oidc/account/sessions', undefined, {signal}),
    enabled,
    staleTime: 15 * 1000,
    refetchOnWindowFocus: false,
  });
}

export function revokeOnlineSession(sessionId: string) {
  return request<void>(`/common/oidc/account/sessions/${encodeURIComponent(sessionId)}`, {method: 'DELETE'});
}

export function revokeOtherOnlineSessions() {
  return request<RevokeOtherSessionsResult>('/common/oidc/account/sessions/others', {method: 'DELETE'});
}
