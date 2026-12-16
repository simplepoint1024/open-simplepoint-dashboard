import {resolveHostComponent} from '@/utils/hostComponent';
import {JSX} from 'react';
import {usePageLocation} from '@simplepoint/shared/page/hooks';
import {pageTabIdentity} from '@simplepoint/shared/page/viewIdentity';
import {Navigate, Route, useLocation} from 'react-router';
import {IframeView} from './IframeView';
import {RetainedRemoteView} from './RetainedRemoteView';
import {parseComponent} from '@/utils/parseComponent';
import {getLazyComponent} from '@/utils/lazyComponent';
import {asyncComponent} from '@simplepoint/components/AsyncComponent';
import {NotFound} from '@/views/errors/NotFound';
import {OrgTenantRequired} from '@/views/errors/OrgTenantRequired';
import {Home} from '@/views/home';
import type {RouteInfo} from '@/store/routes';
import {
    AI_WORKBENCH_ROOT_PATH,
    LEGACY_AI_WORKSPACE_PATH,
    resolveLegacyAiWorkspaceTarget,
} from './legacyAiWorkspace';
import {LEGACY_WORKFLOW_INSTANCES, LEGACY_WORKFLOW_TASKS, migrateWorkflowLocation, resolveWorkflowTargets, type WorkflowTargets} from './legacyWorkflow';

const Profile = asyncComponent(() => import('@/layouts/profile').then(module => ({default: module.Profile})));
const Settings = asyncComponent(() => import('@/layouts/settings').then(module => ({default: module.Settings})));
const TenantHome = asyncComponent(() => import('@/layouts/tenant').then(module => ({default: module.TenantHome})));
const TenantResourcesPage = asyncComponent(() => import('@/layouts/tenant/pages').then(module => ({default: module.TenantResourcesPage})));
const TenantPackagesPage = asyncComponent(() => import('@/layouts/tenant/pages').then(module => ({default: module.TenantPackagesPage})));

function LegacyWorkflowRedirect({targets}: {targets: WorkflowTargets}) {
    const location = useLocation();
    return <Navigate replace to={migrateWorkflowLocation(`${location.pathname}${location.search}${location.hash}`, targets)}/>;
}

export interface RouteItem {
    key: string;
    path: string;
    element: JSX.Element;
}

interface LeafRoute extends RouteInfo {
    uuid?: string;
    path?: string;
    component?: string;
    requireOrgTenant?: boolean;
}

type TranslateFn = (key: string, fallback?: string) => string;

function IframeRouteView({path, source, refreshKeys}: {path: string; source: string; refreshKeys: Record<string, number>}) {
    const identity = pageTabIdentity(usePageLocation());
    return <IframeView key={`iframe-${path}-${refreshKeys[identity] || 0}`} src={source}/>;
}

/**
 * 生成路由
 * @param leafRoutes
 * @param refreshKeyMap
 * @param t
 * @param tenantType current tenant type; PERSONAL tenants are blocked from requireOrgTenant routes
 */
export function renderRoutes(
    leafRoutes: LeafRoute[],
    refreshKeyMap: Record<string, number>,
    t: TranslateFn,
    tenantType?: 'SYSTEM' | 'PLATFORM' | 'PERSONAL' | 'ORGANIZATION',
    remoteRegistryKey?: string,
) {
    const legacyAiWorkspaceTarget = resolveLegacyAiWorkspaceTarget(leafRoutes);
    const workflowTargets = resolveWorkflowTargets(leafRoutes);

    // 1. 静态路由（结构统一）
    const staticRoutes: RouteItem[] = [
        {key: 'root', path: '/', element: <Navigate to="/dashboard" replace/>},
        {key: 'dashboard', path: '/dashboard', element: <Home routes={leafRoutes} tenantType={tenantType} remoteRegistryKey={remoteRegistryKey}/>},
        {
            key: 'ai-workbench-index',
            path: AI_WORKBENCH_ROOT_PATH,
            element: <Navigate to={legacyAiWorkspaceTarget} replace/>,
        },
        {
            key: 'legacy-ai-workspace',
            path: LEGACY_AI_WORKSPACE_PATH,
            element: <Navigate to={legacyAiWorkspaceTarget} replace/>,
        },
        {key: 'profile', path: '/profile', element: <Profile/>},
        {key: 'legacy-workflow-tasks', path: LEGACY_WORKFLOW_TASKS, element: <LegacyWorkflowRedirect targets={workflowTargets}/>},
        {key: 'legacy-workflow-instances', path: LEGACY_WORKFLOW_INSTANCES, element: <LegacyWorkflowRedirect targets={workflowTargets}/>},
        {key: 'tenant', path: '/tenant', element: <TenantHome/>},
        {key: 'settings', path: '/settings', element: <Settings/>},
        {key: '404', path: '*', element: <NotFound/>}
    ];

    // 2. 动态路由（转换成统一结构）
    const dynamicRoutes: RouteItem[] = leafRoutes
        .filter((route): route is LeafRoute & { path: string } => (
            !!route.path
            && route.path !== '/dashboard'
            && route.path !== AI_WORKBENCH_ROOT_PATH
            && route.path !== LEGACY_AI_WORKSPACE_PATH
            && route.path !== LEGACY_WORKFLOW_TASKS
            && route.path !== LEGACY_WORKFLOW_INSTANCES
        ))
        .map((route, idx: number) => {
            const { uuid, path, component, requireOrgTenant } = route;
            const key = uuid || path || String(idx);

            // 个人租户访问需要组织租户的功能时，显示错误页
            if (requireOrgTenant && tenantType === 'PERSONAL') {
                return {key, path, element: <OrgTenantRequired/>};
            }

            const hostComponent = resolveHostComponent(component, path);
            if (hostComponent === 'resources') {
                return {key, path, element: <TenantResourcesPage/>};
            }
            if (hostComponent === 'packages') {
                return {key, path, element: <TenantPackagesPage/>};
            }
            if (hostComponent === 'settings') {
                return {key, path, element: <TenantHome/>};
            }

            const {type, payload} = parseComponent(component);

            // iframe
            if (type === 'iframe') {
                return {
                    key,
                    path,
                    element: <IframeRouteView path={path} source={payload} refreshKeys={refreshKeyMap}/>
                };
            }

            // external link（不加入内部路由）
            if (type === 'external') {
                return null;
            }

            // lazy remote component
            const LazyComp = getLazyComponent(t, component, remoteRegistryKey);
            return {
                key,
                path,
                element: (
                    <RetainedRemoteView
                        component={LazyComp}
                        t={t}
                        path={path}
                        refreshKeys={refreshKeyMap}
                    />
                )
            };
        })
        .filter(Boolean) as RouteItem[];

    // 3. 合并
    const allRoutes: RouteItem[] = [...staticRoutes, ...dynamicRoutes];

    // 4. 渲染 <Route>
    return allRoutes.map(({key, path, element}) => (
        <Route key={key} path={path} element={element}/>
    ));
}
