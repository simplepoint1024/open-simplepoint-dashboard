import {useMemo, useRef} from 'react';
import {Alert} from 'antd';
import type {RJSFSchema, UiSchema} from '@rjsf/utils';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import type {ScheduledJobHandlerType} from '../../api/scheduler';
import {jobHandlerLabel, type EditorState, type JobFormData} from './jobModel';

interface Props {
  editor: EditorState | null;
  formData: JobFormData;
  isPlatform: boolean;
  saving: boolean;
  onChange: (next: JobFormData) => void;
  onClose: () => void;
  onSubmit: (submitted: JobFormData) => void;
}

export default function JobEditorDrawer({
  editor,
  formData,
  isPlatform,
  saving,
  onChange,
  onClose,
  onSubmit,
}: Props) {
  const {t} = useI18n();
  const selected = usePageSelected();
  const formRef = useRef<SFormHandle>(null);
  const isEditingManaged = editor?.mode === 'edit' && editor.job.sourceModule !== 'scheduler';

  const formSchema = useMemo<RJSFSchema>(() => {
    const handlerOptions: Array<{const: ScheduledJobHandlerType; title: string}> = isEditingManaged
      ? [{const: formData.handlerType, title: jobHandlerLabel(t, formData.handlerType)}]
      : [
        ...(isPlatform ? [{const: 'PLATFORM_BUILTIN' as const, title: t('scheduler.handler.PLATFORM_BUILTIN', '平台内置维护')}] : []),
        {const: 'NOTIFICATION_DISPATCH' as const, title: t('scheduler.handler.NOTIFICATION_DISPATCH', '站内通知提醒')},
      ];

    const properties: Record<string, RJSFSchema> = {
      code: {type: 'string', title: t('scheduler.field.code', '任务编码'), minLength: 1, maxLength: 96},
      name: {type: 'string', title: t('scheduler.field.name', '任务名称'), minLength: 1, maxLength: 160},
      description: {type: 'string', title: t('scheduler.field.description', '任务说明'), maxLength: 500},
      handlerType: {
        type: 'string',
        title: t('scheduler.field.handlerType', '执行器类型'),
        oneOf: handlerOptions,
      },
      schedule: {
        type: 'object',
        title: t('scheduler.field.scheduleRule', '调度规则'),
      },
    };
    const required = ['code', 'name', 'handlerType', 'schedule'];

    if (formData.handlerType === 'NOTIFICATION_DISPATCH') {
      properties.notificationTitle = {
        type: 'string',
        title: t('scheduler.field.notificationTitle', '通知标题'),
        maxLength: 200,
      };
      properties.notificationContent = {
        type: 'string',
        title: t('scheduler.field.notificationContent', '通知内容'),
        maxLength: 1000,
      };
      properties.notificationRecipients = {
        type: 'array',
        title: t('scheduler.field.notificationRecipients', '接收人'),
        items: {type: 'string'},
        maxItems: 50,
      };
      properties.notificationLinkUrl = {
        type: 'string',
        title: t('scheduler.field.notificationLinkUrl', '跳转链接'),
        maxLength: 300,
      };
    } else if (formData.handlerType === 'PLATFORM_BUILTIN') {
      properties.builtinTaskKey = {
        type: 'string',
        title: t('scheduler.field.builtinTaskKey', '内置维护任务'),
        oneOf: [
          {const: 'scheduler.heartbeat.ping', title: t('scheduler.builtin.heartbeat', '调度中心心跳自检')},
          {const: 'scheduler.execution.prune', title: t('scheduler.builtin.prune', '清理过期执行历史日志')},
        ],
      };
      if (formData.builtinTaskKey === 'scheduler.execution.prune') {
        properties.retentionDays = {
          type: 'integer',
          title: t('scheduler.field.retentionDays', '日志保留天数'),
          minimum: 1,
          maximum: 3650,
        };
      }
    }

    properties.maxRetries = {
      type: 'integer',
      title: t('scheduler.field.maxRetries', '最大重试次数'),
      minimum: 0,
      maximum: 10,
    };
    properties.retryBackoffSeconds = {
      type: 'integer',
      title: t('scheduler.field.retryBackoffSeconds', '重试退避(秒)'),
      minimum: 5,
      maximum: 3600,
    };
    properties.circuitBreakerThreshold = {
      type: 'integer',
      title: t('scheduler.field.circuitBreakerThreshold', '熔断阈值'),
      minimum: 1,
      maximum: 50,
    };
    if (editor?.mode === 'create') {
      properties.enabled = {
        type: 'boolean',
        title: t('scheduler.field.enabled', '创建后立即启用'),
      };
    }
    return {type: 'object', required, properties};
  }, [editor?.mode, formData.builtinTaskKey, formData.handlerType, isEditingManaged, isPlatform, t]);

  const formUiSchema = useMemo<UiSchema>(() => ({
    code: {'ui:disabled': editor?.mode === 'edit'},
    handlerType: {'ui:disabled': isEditingManaged},
    description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
    notificationContent: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
    notificationRecipients: {'ui:widget': 'UserSelect', 'ui:options': {multiple: true, directory: isPlatform ? 'accounts' : 'tenant'}},
    enabled: {'ui:widget': 'Switch'},
    schedule: {
      'ui:widget': 'ScheduleRule',
      'ui:options': {
        jsonString: false,
        minIntervalSeconds: isPlatform ? 10 : 60,
      },
    },
  }), [editor?.mode, isEditingManaged, isPlatform]);

  return (
    <ResourceDrawer
      open={Boolean(editor) && selected}
      placement="right"
      defaultWidth={760}
      locked={saving}
      title={editor?.mode === 'edit'
        ? t('scheduler.action.edit', '编辑任务')
        : t('scheduler.action.create', '新建任务')}
      onClose={onClose}
    >
      <div style={{display: 'flex', flexDirection: 'column', height: '100%', minHeight: 0, gap: 12}}>
        {isEditingManaged && editor?.mode === 'edit' && (
          <Alert
            type="info"
            showIcon
            title={t(
              'scheduler.message.managedReadOnly',
              '该任务由 {module} 模块自动编排，建议在来源表单或自动化规则中修改',
              {module: editor.job.sourceModule},
            )}
          />
        )}
        <div style={{flex: 1, minHeight: 0, overflow: 'auto', paddingRight: 4}}>
          {editor && (
            <SForm
              ref={formRef}
              schema={formSchema}
              uiSchema={formUiSchema}
              formData={formData}
              i18nNamespaces={['scheduler', 'common']}
              hideSubmit
              disabled={saving}
              onChange={event => onChange(event.formData as JobFormData)}
              onSubmit={event => onSubmit(event.formData as JobFormData)}
            />
          )}
        </div>
        <div style={{display: 'flex', justifyContent: 'flex-end', borderTop: '1px solid rgba(0,0,0,0.08)', paddingTop: 10}}>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            isButtonDisabled={() => saving}
            buttons={[
              {key: 'cancel', sort: 1, text: t('scheduler.action.cancel', '取消')},
              {key: 'save', sort: 2, type: 'primary', text: t('scheduler.action.save', '保存')},
            ]}
            onButtonEvents={{
              cancel: onClose,
              save: () => {formRef.current?.submit();},
            }}
          />
        </div>
      </div>
    </ResourceDrawer>
  );
}
