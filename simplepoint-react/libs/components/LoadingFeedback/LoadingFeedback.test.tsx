import {act, fireEvent, screen} from '@testing-library/react';
import {Alert, Empty} from 'antd';
import {useState} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import TableActions from '../Table/Actions';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import {LoadingBoundary, LoadingPlaceholder} from './index';
import {createLoadingState} from './state';

describe('LoadingFeedback', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    vi.useRealTimers();
    restoreI18n();
  });

  it('stays quiet when idle and shows progressbar then slow status hint on delayed loads', async () => {
    vi.useFakeTimers();

    const {container, rerender} = renderWithPlatform(
      <LoadingBoundary label="正在加载数据...">
        <div>已就绪内容</div>
      </LoadingBoundary>,
    );

    const boundary = container.querySelector('.sp-loading-boundary');
    expect(boundary).toHaveAttribute('aria-busy', 'false');
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();

    rerender(
      <LoadingBoundary label="正在加载数据...">
        <LoadingPlaceholder />
      </LoadingBoundary>,
    );

    // Immediately marks busy, but stays visually quiet before 200ms threshold
    expect(boundary).toHaveAttribute('aria-busy', 'true');
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();

    await act(async () => {
      vi.advanceTimersByTime(200);
    });

    expect(screen.getByRole('progressbar', {name: '正在加载数据...'})).toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();

    await act(async () => {
      vi.advanceTimersByTime(1000);
    });

    expect(screen.getByRole('status')).toHaveTextContent('正在加载数据...');

    // Completing loading clears busy, progressbar, and slow hint after microtask coalescing
    rerender(
      <LoadingBoundary label="正在加载数据...">
        <div>加载完成</div>
      </LoadingBoundary>,
    );

    await act(async () => {
      await Promise.resolve();
    });

    expect(boundary).toHaveAttribute('aria-busy', 'false');
    expect(screen.queryByRole('progressbar')).not.toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
    expect(screen.getByText('加载完成')).toBeInTheDocument();
  });

  it('coalesces microtask handoffs across overlapping placeholders without resetting timers', async () => {
    vi.useFakeTimers();
    const state = createLoadingState(100, 500);

    const stopFirst = state.register();
    expect(state.getSnapshot()).toEqual({busy: true, visible: false, slow: false});

    vi.advanceTimersByTime(100);
    expect(state.getSnapshot()).toEqual({busy: true, visible: true, slow: false});

    // Unregister first and immediately register second in the same turn (MF fallback -> data loader handoff)
    stopFirst();
    const stopSecond = state.register();
    await Promise.resolve();

    expect(state.getSnapshot()).toEqual({busy: true, visible: true, slow: false});

    vi.advanceTimersByTime(400);
    expect(state.getSnapshot()).toEqual({busy: true, visible: true, slow: true});

    stopSecond();
    await Promise.resolve();
    expect(state.getSnapshot()).toEqual({busy: false, visible: false, slow: false});
  });

  it('applies sp-loading-local class when local is true and wraps standalone LoadingPlaceholder', async () => {
    vi.useFakeTimers();
    const {container} = renderWithPlatform(<LoadingPlaceholder />);

    const localBoundary = container.querySelector('.sp-loading-boundary.sp-loading-local');
    expect(localBoundary).toBeInTheDocument();
    expect(localBoundary).toHaveAttribute('aria-busy', 'true');

    await act(async () => {
      vi.advanceTimersByTime(200);
    });

    expect(screen.getByRole('progressbar', {name: '加载中...'})).toBeInTheDocument();
  });

  it('coordinates loading -> error -> retry click -> empty state lifecycle inside LoadingBoundary', async () => {
    vi.useFakeTimers();
    const onRetry = vi.fn();

    function DemoLoader() {
      const [phase, setPhase] = useState<'loading' | 'error' | 'empty'>('loading');
      return (
        <LoadingBoundary label="加载列表中" local>
          {phase === 'loading' && (
            <>
              <LoadingPlaceholder />
              <button type="button" onClick={() => setPhase('error')}>
                模拟失败
              </button>
            </>
          )}
          {phase === 'error' && (
            <Alert
              type="error"
              showIcon
              title="请求失败"
              action={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'retry',
                      sort: 0,
                      icon: 'ReloadOutlined',
                      text: '重试',
                      onClick: () => {
                        onRetry();
                        setPhase('empty');
                      },
                    },
                  ]}
                />
              }
            />
          )}
          {phase === 'empty' && <Empty description="暂无记录" />}
        </LoadingBoundary>
      );
    }

    const {container} = renderWithPlatform(<DemoLoader />);
    const boundary = container.querySelector('.sp-loading-boundary');

    await act(async () => {
      vi.advanceTimersByTime(250);
    });
    expect(boundary).toHaveAttribute('aria-busy', 'true');
    expect(screen.getByRole('progressbar', {name: '加载列表中'})).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', {name: '模拟失败'}));
    await act(async () => {
      await Promise.resolve();
    });

    expect(boundary).toHaveAttribute('aria-busy', 'false');
    expect(screen.getByText('请求失败')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', {name: /重试/}));
    expect(onRetry).toHaveBeenCalledTimes(1);
    expect(screen.getByText('暂无记录')).toBeInTheDocument();
  });
});
