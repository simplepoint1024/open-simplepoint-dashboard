import {
  AnalyticsPortalWidget,
  type PortalWidgetRendererProps,
} from '@simplepoint/components/Portal';

/**
 * Module Federation remote portal widget exposed by `simplepoint-app` as
 * `app/PortalWidgets/AnalyticsEmbed` for embedding Analytics Cockpits and KPI slices.
 */
export default function AnalyticsEmbedRemoteWidget(props: PortalWidgetRendererProps) {
  return <AnalyticsPortalWidget {...props} />;
}
