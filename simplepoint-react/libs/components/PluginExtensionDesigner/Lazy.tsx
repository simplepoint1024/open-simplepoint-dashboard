import {memo} from 'react';
import {asyncComponent} from '../AsyncComponent';

/** Lazy-loaded Tier 3 Visual Low-Code Extension Designer with local retry fallback. */
const LazyPluginExtensionDesigner = asyncComponent(() => import('./index'));

export default memo(LazyPluginExtensionDesigner);
