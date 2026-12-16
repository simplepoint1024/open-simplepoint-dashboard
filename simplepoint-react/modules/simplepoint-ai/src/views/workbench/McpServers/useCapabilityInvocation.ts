import {parseJsonObject} from '@simplepoint/components/JsonObjectEditor/model';
import type {SFormHandle} from '@simplepoint/components/SForm';
import type {RJSFSchema} from '@rjsf/utils';
import validator from '@rjsf/validator-ajv8';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import type {TranslateFn} from '@simplepoint/shared/i18n/translator';
import {App} from 'antd';
import {useCallback, useMemo, useRef, useState} from 'react';
import {
  buildCapabilityArgumentSchema,
  type McpCapabilityPermissions,
  type McpPrompt,
  type McpResource,
  type McpTool,
  type ToolResult,
} from './capabilityModels';

export type CapabilityOperationGuard = {
  begin: () => AbortController | undefined;
  finish: (request: AbortController) => void;
  current: (signal?: AbortSignal) => boolean;
  isSelected: () => boolean;
};

type UseCapabilityInvocationOptions = {
  baseUrl: string;
  serverId?: string;
  permissions: McpCapabilityPermissions;
  operation: CapabilityOperationGuard;
  t: TranslateFn;
};

export function useCapabilityInvocation({
  baseUrl,
  serverId,
  permissions,
  operation,
  t,
}: UseCapabilityInvocationOptions) {
  const {message} = App.useApp();
  const [callingTool, setCallingTool] = useState<McpTool>();
  const [toolArguments, setToolArguments] = useState<Record<string, unknown>>({});
  const [advancedArguments, setAdvancedArguments] = useState(false);
  const [argumentError, setArgumentError] = useState('');
  const resourceFormRef = useRef<SFormHandle>(null);
  const [argumentsJson, setArgumentsJson] = useState('{}');
  const [result, setResult] = useState<ToolResult>();
  const [calling, setCalling] = useState(false);
  const [readingResource, setReadingResource] = useState<string>();
  const [resourceOpen, setResourceOpen] = useState(false);
  const [gettingPrompt, setGettingPrompt] = useState<McpPrompt>();
  const [capabilityResult, setCapabilityResult] = useState<unknown>();
  const mutationLock = useRef(false);

  const argumentSchema = useMemo(
    () => buildCapabilityArgumentSchema(callingTool, gettingPrompt),
    [callingTool, gettingPrompt],
  );

  const resetOnServerChange = useCallback(() => {
    setCallingTool(undefined);
    setReadingResource(undefined);
    setGettingPrompt(undefined);
    setResourceOpen(false);
    setResult(undefined);
    setCapabilityResult(undefined);
  }, []);

  const switchArgumentsMode = useCallback(
    (advanced: boolean) => {
      if (!operation.isSelected() || mutationLock.current) return;
      if (advanced) {
        setArgumentsJson(JSON.stringify(toolArguments, null, 2));
        setArgumentError('');
        setAdvancedArguments(true);
        return;
      }
      try {
        const parsed = parseJsonObject(argumentsJson);
        const errors = validator.validateFormData(parsed, argumentSchema).errors;
        if (errors.length) throw Error(errors[0].stack);
        setToolArguments(parsed);
        setAdvancedArguments(false);
        setArgumentError('');
      } catch (error) {
        setArgumentError((error as Error).message);
      }
    },
    [argumentSchema, argumentsJson, operation, toolArguments],
  );

  const openToolDialog = useCallback(
    (tool: McpTool) => {
      if (!operation.isSelected() || mutationLock.current) return;
      setToolArguments({});
      setArgumentsJson('{}');
      setAdvancedArguments(false);
      setArgumentError('');
      setResult(undefined);
      setCallingTool(tool);
    },
    [operation],
  );

  const openResourceDialog = useCallback(
    (resource: McpResource) => {
      if (!operation.isSelected() || mutationLock.current) return;
      setCapabilityResult(undefined);
      setReadingResource(resource.uri);
      setResourceOpen(true);
    },
    [operation],
  );

  const openPromptDialog = useCallback(
    (prompt: McpPrompt) => {
      if (!operation.isSelected() || mutationLock.current) return;
      setArgumentsJson('{}');
      setToolArguments({});
      setAdvancedArguments(false);
      setArgumentError('');
      setCapabilityResult(undefined);
      setGettingPrompt(prompt);
    },
    [operation],
  );

  const closeToolDialog = useCallback(() => {
    if (!mutationLock.current) setCallingTool(undefined);
  }, []);

  const closeResourceDialog = useCallback(() => {
    if (!mutationLock.current) {
      setResourceOpen(false);
      setReadingResource(undefined);
    }
  }, []);

  const closePromptDialog = useCallback(() => {
    if (!mutationLock.current) setGettingPrompt(undefined);
  }, []);

  const callTool = useCallback(async () => {
    if (!serverId || !callingTool || !permissions.callTool || mutationLock.current) return;
    let args = toolArguments;
    if (advancedArguments) {
      try {
        args = parseJsonObject(argumentsJson);
      } catch {
        message.error(t('ai.mcp.tools.error.arguments', '参数必须是有效的 JSON 对象'));
        return;
      }
    }
    const schema = (callingTool.inputSchema ?? {type: 'object'}) as RJSFSchema;
    const validation = validator.validateFormData(args, schema);
    if (validation.errors.length > 0) {
      message.error(validation.errors[0]?.stack || t('ai.mcp.tools.error.schema', '工具参数不符合输入 Schema'));
      return;
    }
    const request = operation.begin();
    if (!request) return;
    mutationLock.current = true;
    setCalling(true);
    try {
      const response = await post<ToolResult>(
        `${baseUrl}/${serverId}/tools/call`,
        {toolName: callingTool.name, arguments: args},
        {signal: request.signal},
      );
      if (operation.current(request.signal)) setResult(response);
    } catch (error) {
      if (!operation.current(request.signal)) return;
      message.error(resolveApiErrorMessage(error, t('ai.mcp.tools.error.call', '工具调用失败')));
    } finally {
      mutationLock.current = false;
      operation.finish(request);
      if (operation.current()) setCalling(false);
    }
  }, [
    advancedArguments,
    argumentsJson,
    baseUrl,
    callingTool,
    message,
    operation,
    permissions.callTool,
    serverId,
    t,
    toolArguments,
  ]);

  const readResource = useCallback(async () => {
    if (!serverId || !readingResource || !permissions.readResource || mutationLock.current) return;
    const request = operation.begin();
    if (!request) return;
    mutationLock.current = true;
    setCalling(true);
    try {
      const response = await post(
        `${baseUrl}/${serverId}/resources/read`,
        {uri: readingResource},
        {signal: request.signal},
      );
      if (operation.current(request.signal)) setCapabilityResult(response);
    } catch (error) {
      if (!operation.current(request.signal)) return;
      message.error(resolveApiErrorMessage(error, t('ai.mcp.resources.error.read', 'Resource 读取失败')));
    } finally {
      mutationLock.current = false;
      operation.finish(request);
      if (operation.current()) setCalling(false);
    }
  }, [baseUrl, message, operation, permissions.readResource, readingResource, serverId, t]);

  const getPrompt = useCallback(async () => {
    if (!serverId || !gettingPrompt || !permissions.getPrompt || mutationLock.current) return;
    let args: Record<string, unknown>;
    try {
      args = advancedArguments ? parseJsonObject(argumentsJson) : toolArguments;
      const errors = validator.validateFormData(args, argumentSchema).errors;
      if (errors.length) throw Error(errors[0].stack);
    } catch {
      message.error(t('ai.mcp.tools.error.arguments', '参数必须是有效的 JSON 对象'));
      return;
    }
    const request = operation.begin();
    if (!request) return;
    mutationLock.current = true;
    setCalling(true);
    try {
      const response = await post(
        `${baseUrl}/${serverId}/prompts/get`,
        {name: gettingPrompt.name, arguments: args},
        {signal: request.signal},
      );
      if (operation.current(request.signal)) setCapabilityResult(response);
    } catch (error) {
      if (!operation.current(request.signal)) return;
      message.error(resolveApiErrorMessage(error, t('ai.mcp.prompts.error.get', 'Prompt 获取失败')));
    } finally {
      mutationLock.current = false;
      operation.finish(request);
      if (operation.current()) setCalling(false);
    }
  }, [
    advancedArguments,
    argumentSchema,
    argumentsJson,
    baseUrl,
    gettingPrompt,
    message,
    operation,
    permissions.getPrompt,
    serverId,
    t,
    toolArguments,
  ]);

  const handleArgumentsJsonChange = useCallback((next: string) => {
    setArgumentsJson(next);
    setArgumentError('');
  }, []);

  return {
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
    hasOpenDialog: Boolean(callingTool) || resourceOpen || Boolean(gettingPrompt),
    resetOnServerChange,
    switchArgumentsMode,
    setToolArguments,
    handleArgumentsJsonChange,
    setReadingResource,
    openToolDialog,
    openResourceDialog,
    openPromptDialog,
    closeToolDialog,
    closeResourceDialog,
    closePromptDialog,
    callTool,
    readResource,
    getPrompt,
  };
}
