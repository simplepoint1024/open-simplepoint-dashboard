const ownProperty = Object.prototype.hasOwnProperty;

/**
 * ES2020-compatible own-property check matching `Object.hasOwn(target, key)` semantics
 * without calling prototype builtins on target objects.
 */
export function hasOwn(target: object, key: PropertyKey): boolean {
  return ownProperty.call(target, key);
}
