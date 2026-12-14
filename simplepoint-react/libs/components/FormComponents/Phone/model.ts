export const PHONE_COMPONENT = 'field.phone';

export function initializePhoneComponent<T extends {properties: Record<string, {kind: string; value?: string | null}>}>(node: T): T {
  return {
    ...node,
    properties: {
      ...node.properties,
      defaultRegion: node.properties.defaultRegion ?? {kind: 'STRING', value: 'AUTO'},
      allowInternational: node.properties.allowInternational ?? {kind: 'BOOLEAN', value: 'true'},
      requireMobile: node.properties.requireMobile ?? {kind: 'BOOLEAN', value: 'false'},
    },
  };
}
