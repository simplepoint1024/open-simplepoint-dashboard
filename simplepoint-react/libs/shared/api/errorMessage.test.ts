import {describe, expect, it} from 'vitest';
import {createTranslator} from '../i18n/translator';
import {
  isMachineErrorCode,
  localizedServerMessage,
  selectApiErrorMessage,
  translatedServerMessage,
} from './errorMessage';

describe('errorMessage', () => {
  describe('isMachineErrorCode', () => {
    it('recognizes uppercase machine error codes and rejects human text', () => {
      expect(isMachineErrorCode('VALIDATION_FAILED')).toBe(true);
      expect(isMachineErrorCode('ERR_404')).toBe(true);
      expect(isMachineErrorCode('ABC')).toBe(true);

      expect(isMachineErrorCode('AB')).toBe(false);
      expect(isMachineErrorCode('1ERR_CODE')).toBe(false);
      expect(isMachineErrorCode('ValidationFailed')).toBe(false);
      expect(isMachineErrorCode('ERR-CODE')).toBe(false);
      expect(isMachineErrorCode('Invalid input')).toBe(false);
    });
  });

  describe('translatedServerMessage', () => {
    const translate = (key: string, fallback: string) => {
      const dict: Record<string, string> = {
        'workflow.error.conflict': '工作流版本已变更',
        'echo.key': 'echo.key',
      };
      return dict[key] ?? fallback;
    };

    it('translates valid bounded messageKey values', () => {
      expect(translatedServerMessage({messageKey: 'workflow.error.conflict'}, translate)).toBe('工作流版本已变更');
    });

    it('rejects non-object, array, missing, malformed, overlong, or untranslated keys', () => {
      expect(translatedServerMessage(null, translate)).toBeUndefined();
      expect(translatedServerMessage('string', translate)).toBeUndefined();
      expect(translatedServerMessage(['workflow.error.conflict'], translate)).toBeUndefined();
      expect(translatedServerMessage({}, translate)).toBeUndefined();
      expect(translatedServerMessage({messageKey: 123}, translate)).toBeUndefined();
      expect(translatedServerMessage({messageKey: '1bad.key'}, translate)).toBeUndefined();
      expect(translatedServerMessage({messageKey: 'bad key with spaces'}, translate)).toBeUndefined();
      expect(translatedServerMessage({messageKey: `a${'b'.repeat(200)}`}, translate)).toBeUndefined();
      expect(translatedServerMessage({messageKey: 'unknown.key'}, translate)).toBeUndefined();
      expect(translatedServerMessage({messageKey: 'echo.key'}, translate)).toBeUndefined();
    });
  });

  describe('localizedServerMessage', () => {
    it('prefers field-level server validation messages over envelope messageKey', () => {
      const t = createTranslator({
        'form.validation.required': '该字段为必填项',
        'error.generic': '通用错误',
      });
      const payload = {
        code: 'VALIDATION_FAILED',
        messageKey: 'error.generic',
        fieldErrors: [{field: 'name', keyword: 'required', params: {}}],
      };

      expect(localizedServerMessage(payload, t)).toBe('该字段为必填项');
    });

    it('falls back to translatedServerMessage when payload is not a validation failure', () => {
      const t = createTranslator({
        'tenant.error.locked': '租户已锁定',
      });

      expect(localizedServerMessage({messageKey: 'tenant.error.locked'}, t)).toBe('租户已锁定');
      expect(localizedServerMessage({message: 'plain'}, t)).toBeUndefined();
    });
  });

  describe('selectApiErrorMessage', () => {
    it('returns non-machine serverMessage first', () => {
      expect(
        selectApiErrorMessage({
          serverMessage: '用户名已存在',
          errorCode: 'DUPLICATE_USER',
          userMessage: '用户提示',
          fallback: '操作失败',
          errorMessage: 'HTTP 409 Conflict',
        }),
      ).toBe('用户名已存在');
    });

    it('skips machine-code serverMessage and uses fallback when errorCode is present', () => {
      expect(
        selectApiErrorMessage({
          serverMessage: 'DUPLICATE_USER',
          errorCode: 'DUPLICATE_USER',
          userMessage: '内部提示',
          fallback: '保存失败',
          errorMessage: 'HTTP 409 Conflict',
        }),
      ).toBe('保存失败');
    });

    it('uses safe userMessage when serverMessage is absent/machine and errorCode+fallback do not short-circuit', () => {
      expect(
        selectApiErrorMessage({
          serverMessage: 'INTERNAL_ERR',
          userMessage: '服务暂时不可用',
          fallback: '操作失败',
          errorMessage: 'HTTP 500',
        }),
      ).toBe('服务暂时不可用');
    });

    it('filters out machine-code userMessage and falls back to fallback then errorMessage', () => {
      expect(
        selectApiErrorMessage({
          userMessage: 'ERR_TIMEOUT',
          fallback: '请求失败',
          errorMessage: 'HTTP 504',
        }),
      ).toBe('请求失败');

      expect(
        selectApiErrorMessage({
          userMessage: 'ERR_TIMEOUT',
          errorMessage: 'HTTP 504 Gateway Timeout',
        }),
      ).toBe('HTTP 504 Gateway Timeout');
    });
  });
});
