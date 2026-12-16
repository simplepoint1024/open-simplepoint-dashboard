import {useQuery} from '@tanstack/react-query';
import {useEffect} from 'react';
import {get} from '@simplepoint/shared/api/methods';

export type UserRoleClaim = string | { name?: string | null; [key: string]: unknown };

export type UserInfo = {
    sub?: string;
    id?: string;
    username?: string | null;
    preferred_username?: string | null;
    nickname?: string | null;
    name?: string | null;
    email?: string | null;
    emailVerified?: boolean | null;
    email_verified?: boolean | null;
    phone?: string | null;
    phone_number?: string | null;
    phoneNumber?: string | null;
    phoneNumberVerified?: boolean | null;
    phone_number_verified?: boolean | null;
    picture?: string | null;
    address?: string | null;
    birthdate?: string | null;
    familyName?: string | null;
    givenName?: string | null;
    middleName?: string | null;
    family_name?: string | null;
    given_name?: string | null;
    middle_name?: string | null;
    gender?: string | null;
    profile?: string | null;
    website?: string | null;
    locale?: string | null;
    zoneinfo?: string | null;
    twoFactorEnabled?: boolean | null;
    twoFactorEnforced?: boolean | null;
    twoFactorSetupRequired?: boolean | null;
    enabled?: boolean | null;
    super_admin?: boolean | null;
    roles?: UserRoleClaim[];
    sessionIdleTimeoutSeconds?: number;
    sessionAbsoluteExpiresAt?: string;
    sessionPersistent?: boolean;
    createdAt?: string | null;
    updatedAt?: string | null;
    [key: string]: unknown;
};

export type CurrentProfile = {
    id: string;
    nickname?: string | null;
    name?: string | null;
    email?: string | null;
    emailVerified?: boolean | null;
    phoneNumber?: string | null;
    phoneNumberVerified?: boolean | null;
    picture?: string | null;
    address?: string | null;
    birthdate?: string | null;
    familyName?: string | null;
    givenName?: string | null;
    middleName?: string | null;
    gender?: string | null;
    profile?: string | null;
    website?: string | null;
    locale?: string | null;
    zoneinfo?: string | null;
    twoFactorEnabled?: boolean | null;
    enabled?: boolean | null;
    createdAt?: string | null;
    updatedAt?: string | null;
};

function normalizeUserInfo(data: UserInfo): UserInfo {
    if (!data || typeof data !== 'object') {
        return data;
    }

    const normalized = {...data};

    if (normalized.username == null && typeof normalized.preferred_username === 'string') {
        normalized.username = normalized.preferred_username;
    }

    if (normalized.phone == null && typeof normalized.phone_number === 'string') {
        normalized.phone = normalized.phone_number;
    }

    if (normalized.phone == null && typeof normalized.phoneNumber === 'string') {
        normalized.phone = normalized.phoneNumber;
    }

    if (normalized.emailVerified == null && typeof normalized.email_verified === 'boolean') {
        normalized.emailVerified = normalized.email_verified;
    }

    if (normalized.phoneNumberVerified == null && typeof normalized.phone_number_verified === 'boolean') {
        normalized.phoneNumberVerified = normalized.phone_number_verified;
    }

    return normalized;
}

export async function fetchUserInfo(): Promise<UserInfo> {
    return normalizeUserInfo(await get<UserInfo>('/userinfo'));
}

export function useUserInfo() {
    // 读取会话缓存作为初始数据，提升首屏速度
    let cached: UserInfo | undefined;
    try {
        const raw = sessionStorage.getItem('sp.userinfo');
        cached = raw ? normalizeUserInfo(JSON.parse(raw) as UserInfo) : undefined;
    } catch (e) {
        console.warn('[user] Failed to read cached userinfo:', e);
    }

    const result = useQuery({
        queryKey: ['userinfo'],
        queryFn: fetchUserInfo,
        // 2 分钟内视为新鲜数据，避免重复拉取
        staleTime: 2 * 60 * 1000,
        // 页面重新获得焦点不强制刷新
        refetchOnWindowFocus: false,
        // 用缓存作为初始值（可选）
        initialData: cached,
        // 会话缓存只用于首屏兜底展示，但应立即后台回源，避免 2FA 等状态变更被旧值卡住
        initialDataUpdatedAt: cached ? 0 : undefined,
    });

    useEffect(() => {
        if (result.data) {
            try {
                sessionStorage.setItem('sp.userinfo', JSON.stringify(result.data));
                window.dispatchEvent(new Event('sp-userinfo-changed'));
            } catch (e) {
                console.warn('[user] Failed to cache userinfo:', e);
            }
        }
    }, [result.data]);

    return result;
}

export async function fetchCurrentProfile(): Promise<CurrentProfile> {
    return get<CurrentProfile>('/common/users/me');
}

export function useCurrentProfile() {
    return useQuery({
        queryKey: ['current-profile'],
        queryFn: fetchCurrentProfile,
        staleTime: 60 * 1000,
        refetchOnWindowFocus: false,
    });
}
