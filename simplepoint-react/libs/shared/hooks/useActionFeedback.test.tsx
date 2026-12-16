import {renderHook} from '@testing-library/react';
import {App} from 'antd';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {HttpError} from '../api/client';
import {useActionFeedback} from './useActionFeedback';

describe('useActionFeedback', () => {
  const messageError = vi.fn();

  beforeEach(() => {
    messageError.mockClear();
    vi.spyOn(App, 'useApp').mockReturnValue({
      message: {
        error: messageError,
        info: vi.fn(),
        success: vi.fn(),
        warning: vi.fn(),
        loading: vi.fn(),
        open: vi.fn(),
        destroy: vi.fn(),
      },
      modal: {confirm: vi.fn(), info: vi.fn(), success: vi.fn(), error: vi.fn(), warning: vi.fn()},
      notification: {open: vi.fn(), success: vi.fn(), error: vi.fn(), info: vi.fn(), warning: vi.fn(), destroy: vi.fn()},
    } as unknown as ReturnType<typeof App.useApp>);
  });

  afterEach(() => {
    delete window.spI18n;
    vi.restoreAllMocks();
  });

  it('runs actions, returns success, and prevents concurrent duplicate submissions', async () => {
    const {result} = renderHook(() => useActionFeedback());
    let resolvePending!: (value: string) => void;

    const first = result.current('save', () => new Promise<string>((r) => {
      resolvePending = r;
    }));
    const second = await result.current('save', async () => 'ignored');
    expect(second).toEqual({status: 'busy'});

    resolvePending('saved');
    await expect(first).resolves.toEqual({status: 'success', value: 'saved'});
    expect(messageError).not.toHaveBeenCalled();
  });

  it('suppresses toast for Ant Form validation errors, abort errors, and already-notified HttpErrors', async () => {
    const {result} = renderHook(() => useActionFeedback());

    await expect(
      result.current('validate', async () => {
        throw {errorFields: [{name: ['code'], errors: ['Required']}]};
      }),
    ).resolves.toEqual({status: 'failed'});

    await expect(
      result.current('abort', async () => {
        throw new HttpError(0, 'Aborted', undefined, {kind: 'abort'});
      }),
    ).resolves.toEqual({status: 'failed'});

    await expect(
      result.current('notified', async () => {
        throw new HttpError(500, 'Internal', undefined, {__notified: true, userMessage: 'Already shown'});
      }),
    ).resolves.toEqual({status: 'failed'});

    expect(messageError).not.toHaveBeenCalled();
  });

  it('displays resolved error messages and localized fallback for unhandled failures', async () => {
    window.spI18n = {
      locale: 'en-US',
      messages: {'error.operationFailed': 'Operation failed'},
      t: (key: string, fallback?: string | Record<string, unknown>) =>
        key === 'error.operationFailed' ? 'Operation failed' : (typeof fallback === 'string' ? fallback : key),
      setLocale: vi.fn(),
      ensure: vi.fn(),
    };

    const {result} = renderHook(() => useActionFeedback());

    await result.current('http-fail', async () => {
      throw new HttpError(409, 'Conflict', undefined, {data: {message: 'Record modified'}, userMessage: 'Record modified'});
    });
    expect(messageError).toHaveBeenLastCalledWith('Record modified');

    await result.current('err-fail', async () => {
      throw new Error('Unexpected failure');
    });
    expect(messageError).toHaveBeenLastCalledWith('Unexpected failure');

    await result.current('unknown-fail', async () => {
      throw null;
    });
    expect(messageError).toHaveBeenLastCalledWith('Operation failed');
    expect(messageError).toHaveBeenCalledTimes(3);
  });
});
