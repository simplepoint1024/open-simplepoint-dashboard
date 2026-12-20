import {useEffect} from 'react';
import {useLocation} from 'react-router';
import {DEFAULT_APP_TITLE, resolveDocumentTitle} from './documentTitle';

export function TitleSync({
  leafRoutes,
  t,
}: {
  leafRoutes: Array<{ path?: string; title?: string; label?: string }>,
  t: (k: string, d?: string) => string,
}) {
  const location = useLocation();
  useEffect(() => {
    const current = leafRoutes.find(n => n.path === location.pathname);
    const localizedPageTitle = location.pathname === '/dashboard' ? t('menu.home', '首页')
      : location.pathname === '/m' || location.pathname.startsWith('/m/') ? 'SimplePoint Mobile'
      : current?.title ? t(current.title, current.label || current.title) : current?.label || '';
    const appTitle = t('app.title', DEFAULT_APP_TITLE);
    document.title = resolveDocumentTitle(localizedPageTitle, appTitle);
  }, [location.pathname, leafRoutes, t]);
  return null;
}
