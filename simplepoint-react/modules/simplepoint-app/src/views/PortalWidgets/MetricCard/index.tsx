import {
  MetricCardPortalWidget,
  type PortalWidgetRendererProps,
} from '@simplepoint/components/Portal';

/**
 * Module Federation remote portal widget exposed by `simplepoint-app` as
 * `app/PortalWidgets/MetricCard` for lightweight low-code KPI cards in the portal.
 */
export default function MetricCardRemoteWidget(props: PortalWidgetRendererProps) {
  return <MetricCardPortalWidget {...props} />;
}
