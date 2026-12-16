import {hasVisibleNavigation} from '@/store/routes/visibility';
import {createIcon} from "@simplepoint/shared/types/icon";
import {getRouteKey, RouteInfo, MenuItemType} from "@/store/routes";
import type {MenuProps} from "antd";
import I18nText from '@/i18n/Text';
import {cancelPrefetchLazyComponent, prefetchLazyComponent} from '@/utils/lazyComponent';

/**
 * Build a single menu item from a resource route node.
 */
const toMenuItem = (
  route: RouteInfo,
  navigate: (path: string) => void,
  remoteRegistryKey?: string,
  children?: MenuItemType[],
): MenuItemType => {
  const existsChildren = !!children && children.length > 0;
  const component = route.component;
  const isExternal = typeof component === 'string' && component.startsWith('external:');
  const externalUrl = isExternal ? component!.slice('external:'.length) : undefined;
  const menuType = route.routeKind === 'group' || route.routeKind === 'divider'
    ? route.routeKind
    : undefined;
  const prefetch = () => prefetchLazyComponent(component, remoteRegistryKey);
  const cancelPrefetch = () => cancelPrefetchLazyComponent(component, remoteRegistryKey);

  return {
    key: getRouteKey(route),
    label: (
      <span
        onPointerEnter={prefetch}
        onPointerLeave={cancelPrefetch}
        onPointerDown={() => prefetchLazyComponent(component, remoteRegistryKey, true)}
        onFocus={prefetch}
        onBlur={cancelPrefetch}
      >
        <I18nText k={route.title || ''} fallback={route.label || ''} />
      </span>
    ),
    icon: route.icon ? createIcon(route.icon) : undefined,
    // Ant Design infers a collapsible SubMenu from children. Only visual groups
    // and dividers are represented through its `type` field.
    type: menuType,
    danger: route.danger ?? undefined,
    disabled: route.disabled ?? undefined,
    component,
    ...(existsChildren ? { children } : {}),
    ...(!existsChildren ? {
      onClick: () => {
        if (isExternal && externalUrl) {
          try { window.open(externalUrl, '_blank', 'noopener,noreferrer'); } catch { /* blocked */ }
          return;
        }
        if (route.path) navigate(route.path);
      }
    } : {}),
  } as MenuItemType;
};

/**
 * 基于拍平(parentId)关系构建导航（保持返回数据原始顺序）
 */
const buildNavigationFromFlat = (
  routes: RouteInfo[],
  navigate: (path: string) => void,
  remoteRegistryKey?: string,
  parent: string | number | undefined = undefined,
): MenuItemType[] => {
  return routes
    .filter((route) => route.parentId === parent && route.routeKind !== 'hidden')
    .flatMap((route) => {
      const children = buildNavigationFromFlat(routes, navigate, remoteRegistryKey, route.id);
      return hasVisibleNavigation(route, children.length)
        ? [toMenuItem(route, navigate, remoteRegistryKey, children)] : [];
    });
};

/**
 * 基于树结构(children)构建导航（保持返回数据原始顺序）
 */
const buildNavigationFromTree = (
  nodes: RouteInfo[],
  navigate: (path: string) => void,
  remoteRegistryKey?: string,
): MenuItemType[] => {
  return (nodes || []).filter(route => route.routeKind !== 'hidden').flatMap((route) => {
    const raw = route.children;
    const builtChildren = Array.isArray(raw) && raw.length > 0
      ? buildNavigationFromTree(raw, navigate, remoteRegistryKey)
      : undefined;
    return hasVisibleNavigation(route, builtChildren?.length ?? 0)
      ? [toMenuItem(route, navigate, remoteRegistryKey, builtChildren)] : [];
  });
};

/**
 * 构建导航菜单：自动识别传入数据为拍平还是树结构
 */
export const buildNavigation = (
  routes: RouteInfo[],
  navigate: (path: string) => void,
  remoteRegistryKey?: string,
): MenuItemType[] => {
  const isTreeData = Array.isArray(routes) && routes.some(route => Array.isArray(route.children));
  return isTreeData
    ? buildNavigationFromTree(routes, navigate, remoteRegistryKey)
    : buildNavigationFromFlat(routes, navigate, remoteRegistryKey, undefined);
};

/** 构建侧边菜单配置 */
export const buildSideNavigation = (
  navigate: (path: string) => void,
  routeData: RouteInfo[],
  remoteRegistryKey?: string,
): MenuProps => {
  return { items: buildNavigation(routeData, navigate, remoteRegistryKey) };
};
