import {useMemo, useRef, useState} from 'react';
import type {AnalyticsTargetPage, DashboardView} from '../DashboardDesigner/types';
import type {PortalWidgetDefinition, PortalWidgetInstance} from './types';
import {
  ApprovalCenterConfigEditor,
  FormQuickCreateConfigEditor,
  MetricCardConfigEditor,
  PresetFiltersEditor,
  TabsLayoutConfigEditor,
} from './WidgetBusinessConfigEditors';
import {
  AdminHealthConfigEditor,
  ScheduleAgendaConfigEditor,
  TeamDirectoryConfigEditor,
  TrustedEmbedConfigEditor,
} from './WidgetCollabConfigEditors';
import {
  AiAgentChatConfigEditor,
  AiAssistantConfigEditor,
  BannerCarouselConfigEditor,
  ContentAnnouncementsConfigEditor,
  ContentNewsFeedConfigEditor,
  ContentPoliciesConfigEditor,
  FeaturedDocsConfigEditor,
} from './WidgetContentConfigEditors';
import {WidgetGovernanceEditor} from './WidgetGovernanceEditor';
import {V2_CONFIGURABLE_WIDGET_TYPES} from './widgetConfigUtils.ts';

export {PresetFiltersEditor, V2_CONFIGURABLE_WIDGET_TYPES, WidgetGovernanceEditor};

export interface WidgetV2ConfigEditorsProps {
  widget: PortalWidgetInstance;
  catalog: readonly PortalWidgetDefinition[];
  dashboards: readonly DashboardView[];
  targets: readonly AnalyticsTargetPage[];
  locale: string;
  disabled?: boolean;
  t: (key: string, fallback?: string) => string;
  updateConfig: (patch: Record<string, unknown>) => void;
}

/** Visual config editors for all 11 standardized Portal V2 widgets. */
export function WidgetV2ConfigEditors({
  widget,
  catalog,
  dashboards,
  targets,
  locale,
  disabled,
  updateConfig,
}: WidgetV2ConfigEditorsProps) {
  const [uploadingKey, setUploadingKey] = useState<string | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const uploadCallbackRef = useRef<((file: File) => Promise<void>) | null>(null);

  const triggerFileUpload = (accept: string, handler: (file: File) => Promise<void>) => {
    uploadCallbackRef.current = handler;
    if (fileInputRef.current) {
      fileInputRef.current.accept = accept;
      fileInputRef.current.value = '';
      fileInputRef.current.click();
    }
  };

  const targetOptions = useMemo(
    () =>
      targets.map(target => ({
        value: `${target.applicationId}::${target.pageId}`,
        label: `${target.applicationName} / ${target.pageName}`,
      })),
    [targets],
  );

  return (
    <>
      <input
        ref={fileInputRef}
        type="file"
        style={{display: 'none'}}
        onChange={e => {
          const file = e.target.files?.[0];
          if (file && uploadCallbackRef.current) {
            void uploadCallbackRef.current(file);
          }
        }}
      />

      {widget.widgetType === 'workflow.approval-center' && (
        <ApprovalCenterConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'app.form-quick-create' && (
        <FormQuickCreateConfigEditor
          widget={widget}
          targets={targets}
          targetOptions={targetOptions}
          disabled={disabled}
          updateConfig={updateConfig}
        />
      )}

      {widget.widgetType === 'app.metric-card' && (
        <MetricCardConfigEditor
          widget={widget}
          targets={targets}
          targetOptions={targetOptions}
          disabled={disabled}
          updateConfig={updateConfig}
        />
      )}

      {widget.widgetType === 'layout.tabs' && (
        <TabsLayoutConfigEditor
          widget={widget}
          catalog={catalog}
          dashboards={dashboards}
          targetOptions={targetOptions}
          locale={locale}
          disabled={disabled}
          updateConfig={updateConfig}
        />
      )}

      {widget.widgetType === 'ai.assistant-entry' && (
        <AiAssistantConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'ai.agent-chat' && (
        <AiAgentChatConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'content.announcements' && (
        <ContentAnnouncementsConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'content.policies' && (
        <ContentPoliciesConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'content.news-feed' && (
        <ContentNewsFeedConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'content.banner-carousel' && (
        <BannerCarouselConfigEditor
          widget={widget}
          disabled={disabled}
          uploadingKey={uploadingKey}
          setUploadingKey={setUploadingKey}
          triggerFileUpload={triggerFileUpload}
          updateConfig={updateConfig}
        />
      )}

      {widget.widgetType === 'personal.schedule-agenda' && (
        <ScheduleAgendaConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'contacts.team-directory' && (
        <TeamDirectoryConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'storage.featured-docs' && (
        <FeaturedDocsConfigEditor
          widget={widget}
          disabled={disabled}
          updateConfig={updateConfig}
        />
      )}

      {widget.widgetType === 'ops.admin-health' && (
        <AdminHealthConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}

      {widget.widgetType === 'extension.trusted-embed' && (
        <TrustedEmbedConfigEditor widget={widget} disabled={disabled} updateConfig={updateConfig} />
      )}
    </>
  );
}
