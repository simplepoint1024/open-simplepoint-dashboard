import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import type {RJSFSchema} from '@rjsf/utils';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {Alert, Modal, Space, Spin, Switch, Tag, Typography} from 'antd';
import {lazy, Suspense, type RefObject} from 'react';
import type {McpPrompt, McpTool, ToolResult} from './capabilityModels';

const {Paragraph, Text} = Typography;
const JsonObjectEditor = lazy(() => import('@simplepoint/components/JsonObjectEditor'));

export type CapabilityInvocationModalsProps = {
  t: TranslateFn;
  selected: boolean;
  calling: boolean;
  callingTool?: McpTool;
  gettingPrompt?: McpPrompt;
  resourceOpen: boolean;
  readingResource?: string;
  resourceFormRef: RefObject<SFormHandle | null>;
  argumentSchema: RJSFSchema;
  toolArguments: Record<string, unknown>;
  advancedArguments: boolean;
  argumentsJson: string;
  argumentError: string;
  result?: ToolResult;
  capabilityResult?: unknown;
  onSwitchArgumentsMode: (advanced: boolean) => void;
  onToolArgumentsChange: (next: Record<string, unknown>) => void;
  onArgumentsJsonChange: (next: string) => void;
  onReadingResourceChange: (next: string) => void;
  onCallTool: () => void;
  onCloseTool: () => void;
  onReadResource: () => void;
  onCloseResource: () => void;
  onGetPrompt: () => void;
  onClosePrompt: () => void;
};

export function CapabilityInvocationModals({
  t,
  selected,
  calling,
  callingTool,
  gettingPrompt,
  resourceOpen,
  readingResource,
  resourceFormRef,
  argumentSchema,
  toolArguments,
  advancedArguments,
  argumentsJson,
  argumentError,
  result,
  capabilityResult,
  onSwitchArgumentsMode,
  onToolArgumentsChange,
  onArgumentsJsonChange,
  onReadingResourceChange,
  onCallTool,
  onCloseTool,
  onReadResource,
  onCloseResource,
  onGetPrompt,
  onClosePrompt,
}: CapabilityInvocationModalsProps) {
  const argumentsEditor = (
    <div style={{display: 'grid', gap: 12}}>
      <Space>
        <Text>{t('ai.mcp.tools.arguments', '调用参数')}</Text>
        <Switch disabled={calling} size="small" checked={advancedArguments} onChange={onSwitchArgumentsMode} />
        <Text type="secondary">{t('ai.mcp.tools.arguments.advanced', '高级 JSON')}</Text>
      </Space>
      {argumentError && <Alert type="warning" showIcon title={argumentError} />}
      {advancedArguments ? (
        <Suspense fallback={<Spin size="small" />}>
          <JsonObjectEditor
            disabled={calling}
            value={argumentsJson}
            onChange={onArgumentsJsonChange}
          />
        </Suspense>
      ) : (
        <SForm
          disabled={calling}
          schema={argumentSchema}
          formData={toolArguments}
          hideSubmit
          liveValidate
          onChange={event => onToolArgumentsChange(event.formData ?? {})}
        />
      )}
    </div>
  );

  return (
    <>
      <Modal
        wrapClassName="mcp-capability-dialog mcp-tool-dialog"
        open={Boolean(callingTool) && selected}
        destroyOnHidden={!callingTool}
        title={`${t('ai.mcp.tools.call', '调用')} · ${callingTool?.name || ''}`}
        okText={t('ai.mcp.tools.call', '调用')}
        confirmLoading={calling}
        width={760}
        onOk={onCallTool}
        closable={!calling}
        maskClosable={!calling}
        keyboard={!calling}
        cancelButtonProps={{disabled: calling}}
        onCancel={onCloseTool}
      >
        <div style={{display: 'grid', gap: 16}}>
          {argumentsEditor}
          {result && (
            <div>
              <Text>{t('ai.mcp.tools.result', '调用结果')}</Text>
              <Tag color={result.error ? 'red' : 'green'}>
                {result.error
                  ? t('ai.mcp.tools.result.error', '调用失败')
                  : t('ai.mcp.tools.result.success', '调用成功')}
              </Tag>
              <Paragraph>
                <pre
                  style={{
                    whiteSpace: 'pre-wrap',
                    maxHeight: 320,
                    overflow: 'auto',
                  }}
                >
                  {JSON.stringify(result, null, 2)}
                </pre>
              </Paragraph>
            </div>
          )}
        </div>
      </Modal>
      <Modal
        wrapClassName="mcp-capability-dialog mcp-resource-dialog"
        open={resourceOpen && selected}
        destroyOnHidden={!resourceOpen}
        title={t('ai.mcp.resources.read', '读取 Resource')}
        okText={t('ai.mcp.resources.read', '读取')}
        confirmLoading={calling}
        width={760}
        onOk={() => resourceFormRef.current?.submit()}
        closable={!calling}
        maskClosable={!calling}
        keyboard={!calling}
        cancelButtonProps={{disabled: calling}}
        onCancel={onCloseResource}
      >
        <SForm
          ref={resourceFormRef}
          hideSubmit
          disabled={calling}
          schema={{
            type: 'object',
            required: ['uri'],
            properties: {
              uri: {
                type: 'string',
                title: t('ai.mcp.resources.uri', 'Resource URI'),
                minLength: 1,
                pattern: '\\S',
              },
            },
          }}
          formData={{uri: readingResource}}
          onChange={event => onReadingResourceChange(event.formData?.uri ?? '')}
          onSubmit={onReadResource}
        />
        {capabilityResult !== undefined && (
          <Paragraph>
            <pre
              style={{
                whiteSpace: 'pre-wrap',
                maxHeight: 360,
                overflow: 'auto',
              }}
            >
              {JSON.stringify(capabilityResult, null, 2)}
            </pre>
          </Paragraph>
        )}
      </Modal>
      <Modal
        wrapClassName="mcp-capability-dialog mcp-prompt-dialog"
        open={Boolean(gettingPrompt) && selected}
        destroyOnHidden={!gettingPrompt}
        title={`${t('ai.mcp.prompts.get', '获取 Prompt')} · ${gettingPrompt?.name || ''}`}
        okText={t('ai.mcp.prompts.get', '获取')}
        confirmLoading={calling}
        width={760}
        onOk={onGetPrompt}
        closable={!calling}
        maskClosable={!calling}
        keyboard={!calling}
        cancelButtonProps={{disabled: calling}}
        onCancel={onClosePrompt}
      >
        <div style={{display: 'grid', gap: 16}}>
          {argumentsEditor}
          {capabilityResult !== undefined && (
            <Paragraph>
              <pre
                style={{
                  whiteSpace: 'pre-wrap',
                  maxHeight: 360,
                  overflow: 'auto',
                }}
              >
                {JSON.stringify(capabilityResult, null, 2)}
              </pre>
            </Paragraph>
          )}
        </div>
      </Modal>
    </>
  );
}
