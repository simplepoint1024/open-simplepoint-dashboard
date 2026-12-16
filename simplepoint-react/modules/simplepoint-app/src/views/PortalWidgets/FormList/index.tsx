import {
  FormListPortalWidget,
  type PortalWidgetRendererProps,
} from '@simplepoint/components/Portal';

/**
 * Module Federation remote portal widget exposed by `simplepoint-app` as
 * `app/PortalWidgets/FormList` for embedding published low-code form micro-lists.
 */
export default function FormListRemoteWidget(props: PortalWidgetRendererProps) {
  return <FormListPortalWidget {...props} />;
}
