import type {RJSFSchema} from '@rjsf/utils';

export type McpServer = {
  id: string;
  name?: string;
  code?: string;
  status?: string;
  enabled?: boolean;
};

export type McpTool = {
  name: string;
  title?: string;
  description?: string;
  inputSchema?: Record<string, unknown>;
  outputSchema?: Record<string, unknown>;
};

export type McpResource = {
  uri: string;
  name: string;
  title?: string;
  description?: string;
  mimeType?: string;
};

export type McpResourceTemplate = {
  uriTemplate: string;
  name: string;
  title?: string;
  description?: string;
  mimeType?: string;
};

export type McpPromptArgument = {
  name: string;
  title?: string;
  description?: string;
  required?: boolean;
};

export type McpPrompt = {
  name: string;
  title?: string;
  description?: string;
  arguments?: McpPromptArgument[];
};

export type ToolResult = {
  content?: Array<Record<string, unknown>>;
  error?: boolean;
  structuredContent?: unknown;
  meta?: Record<string, unknown>;
};

export type McpCapabilitySnapshotSummary = {
  id: string;
  protocolVersion: string;
  remoteServerName: string;
  remoteServerVersion: string;
  schemaHash: string;
  discoveredAt: string;
  active: boolean;
  toolCount: number;
  resourceCount: number;
  resourceTemplateCount: number;
  promptCount: number;
};

export type McpCapabilitySnapshotDetails = McpCapabilitySnapshotSummary & {
  capabilities?: Record<string, unknown>;
  tools: McpTool[];
  resources: McpResource[];
  resourceTemplates: McpResourceTemplate[];
  prompts: McpPrompt[];
};

export type SnapshotComparison = {
  current: McpCapabilitySnapshotDetails;
  previous?: McpCapabilitySnapshotDetails;
};

export type SnapshotDiffType = 'TOOL' | 'RESOURCE' | 'RESOURCE_TEMPLATE' | 'PROMPT';

export type SnapshotDiffRow = {
  type: SnapshotDiffType;
  added: string[];
  removed: string[];
};

export type McpCapabilityPermissions = {
  callTool: boolean;
  readResource: boolean;
  getPrompt: boolean;
  viewCapabilities: boolean;
};

export type McpCapabilitiesProps = {
  initialServerId?: string;
};

export const DEFAULT_CAPABILITY_PERMISSIONS: McpCapabilityPermissions = {
  callTool: false,
  readResource: false,
  getPrompt: false,
  viewCapabilities: false,
};

export function resolveCapabilityPermissions(
  data?: McpCapabilityPermissions,
  error?: unknown,
): McpCapabilityPermissions {
  if (error || !data) {
    return DEFAULT_CAPABILITY_PERMISSIONS;
  }
  return data;
}

export function buildCapabilityArgumentSchema(
  callingTool?: McpTool,
  gettingPrompt?: McpPrompt,
): RJSFSchema {
  if (callingTool?.inputSchema) {
    return callingTool.inputSchema as RJSFSchema;
  }
  const promptArguments = gettingPrompt?.arguments ?? [];
  return {
    type: 'object',
    additionalProperties: false,
    properties: Object.fromEntries(
      promptArguments.map(argument => [
        argument.name,
        {
          type: 'string',
          title: argument.title || argument.name,
          description: argument.description,
        },
      ]),
    ),
    required: promptArguments.filter(argument => argument.required).map(argument => argument.name),
  };
}

export function computeSnapshotDiff(comparison?: SnapshotComparison): SnapshotDiffRow[] {
  if (!comparison) {
    return [];
  }
  const {current, previous} = comparison;
  const groups: Array<{type: SnapshotDiffType; current: string[]; previous: string[]}> = [
    {
      type: 'TOOL',
      current: current.tools.map(item => item.name),
      previous: previous?.tools.map(item => item.name) ?? [],
    },
    {
      type: 'RESOURCE',
      current: current.resources.map(item => item.uri),
      previous: previous?.resources.map(item => item.uri) ?? [],
    },
    {
      type: 'RESOURCE_TEMPLATE',
      current: current.resourceTemplates.map(item => item.uriTemplate),
      previous: previous?.resourceTemplates.map(item => item.uriTemplate) ?? [],
    },
    {
      type: 'PROMPT',
      current: current.prompts.map(item => item.name),
      previous: previous?.prompts.map(item => item.name) ?? [],
    },
  ];
  return groups.map(group => {
    const currentNames = new Set(group.current);
    const previousNames = new Set(group.previous);
    return {
      type: group.type,
      added: group.current.filter(name => !previousNames.has(name)),
      removed: group.previous.filter(name => !currentNames.has(name)),
    };
  });
}

export function formatPromptArgumentsSummary(args?: McpPromptArgument[]): string {
  return (args ?? [])
    .map(argument => `${argument.name}${argument.required ? '*' : ''}`)
    .join(', ') || '-';
}

export function formatSchemaHashPreview(hash?: string, maxLength = 16): string {
  if (!hash) {
    return '-';
  }
  return `${hash.slice(0, maxLength)}…`;
}

export function formatJsonPreview(value: unknown, pretty = false): string {
  return JSON.stringify(value ?? {}, null, pretty ? 2 : undefined);
}
