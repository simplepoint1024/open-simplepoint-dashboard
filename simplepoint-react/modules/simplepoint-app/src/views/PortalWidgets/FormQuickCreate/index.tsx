import {
  FormQuickCreatePortalWidget,
  type PortalWidgetRendererProps,
} from '@simplepoint/components/Portal';

/**
 * Module Federation remote portal widget exposed by `simplepoint-app` as
 * `app/PortalWidgets/FormQuickCreate` for one-click published form launch from the portal.
 */
export default function FormQuickCreateRemoteWidget(props: PortalWidgetRendererProps) {
  return <FormQuickCreatePortalWidget {...props} />;
}
