import {act, fireEvent, screen, waitFor} from '@testing-library/react';
import {afterAll, afterEach, beforeAll, beforeEach, describe, expect, it} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import ResizableSidebar from './index';

describe('ResizableSidebar', () => {
  let restoreI18n: () => void;
  let originalResizeObserver: typeof globalThis.ResizeObserver;

  beforeAll(() => {
    originalResizeObserver = globalThis.ResizeObserver;

    globalThis.ResizeObserver = class MeasuringResizeObserver {
      private readonly callback: ResizeObserverCallback;

      constructor(callback: ResizeObserverCallback) {
        this.callback = callback;
      }

      observe(target: Element) {
        Object.defineProperty(target, 'offsetWidth', {configurable: true, value: 1000});
        Object.defineProperty(target, 'offsetHeight', {configurable: true, value: 600});
        Object.defineProperty(target, 'getBoundingClientRect', {
          configurable: true,
          value: () => ({
            width: 1000,
            height: 600,
            top: 0,
            left: 0,
            bottom: 600,
            right: 1000,
            x: 0,
            y: 0,
            toJSON: () => ({}),
          }),
        });
        const entry = {
          target,
          contentRect: {
            width: 1000,
            height: 600,
            top: 0,
            left: 0,
            bottom: 600,
            right: 1000,
            x: 0,
            y: 0,
            toJSON: () => ({}),
          },
          borderBoxSize: [{inlineSize: 1000, blockSize: 600}],
          contentBoxSize: [{inlineSize: 1000, blockSize: 600}],
          devicePixelContentBoxSize: [{inlineSize: 1000, blockSize: 600}],
        } as unknown as ResizeObserverEntry;
        // Defer so @rc-component/resize-observer registers the listener after calling observe()
        queueMicrotask(() => {
          act(() => {
            this.callback([entry], this as unknown as ResizeObserver);
          });
        });
      }

      unobserve() {
        // No-op
      }

      disconnect() {
        // No-op
      }
    };
  });

  afterAll(() => {
    globalThis.ResizeObserver = originalResizeObserver;
  });

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    restoreI18n();
  });

  it('renders main content and sidebar panels with default width applied', async () => {
    const {container} = renderWithPlatform(
      <ResizableSidebar defaultWidth={360} sidebar={<aside data-testid="sidebar-pane">配置属性</aside>}>
        <section data-testid="main-pane">主编辑区</section>
      </ResizableSidebar>,
    );

    expect(container.querySelector('.sp-resizable-sidebar')).toBeInTheDocument();
    expect(container.querySelector('.sp-resizable-sidebar-main')).toBeInTheDocument();
    expect(screen.getByTestId('main-pane')).toHaveTextContent('主编辑区');
    expect(screen.getByTestId('sidebar-pane')).toHaveTextContent('配置属性');

    const sidebarPanel = container.querySelector<HTMLElement>('.sp-resizable-sidebar-panel');
    expect(sidebarPanel).toBeInTheDocument();
    await waitFor(() => {
      expect(sidebarPanel?.style.flexBasis).toBe('360px');
    });
  });

  it('collapses and expands the sidebar while keeping sidebar content mounted', async () => {
    const {container} = renderWithPlatform(
      <ResizableSidebar defaultWidth={300} sidebar={<div data-testid="sidebar-state">保留的状态</div>}>
        <div>工作区</div>
      </ResizableSidebar>,
    );

    const sidebarPanel = container.querySelector<HTMLElement>('.sp-resizable-sidebar-panel');
    await waitFor(() => {
      expect(sidebarPanel?.style.flexBasis).toBe('300px');
    });

    const collapseBtn = await waitFor(() => {
      const btn = container.querySelector<HTMLElement>('.ant-splitter-bar-collapse-bar-end');
      expect(btn).toBeInTheDocument();
      return btn as HTMLElement;
    });

    // Collapse the sidebar
    fireEvent.click(collapseBtn);

    await waitFor(() => {
      expect(sidebarPanel).toHaveClass('ant-splitter-panel-hidden');
    });
    // destroyOnHidden={false} keeps sidebar mounted in DOM while hidden
    expect(screen.getByTestId('sidebar-state')).toBeInTheDocument();

    // Expand the sidebar back to its previous width
    const expandBtn = await waitFor(() => {
      const btn = container.querySelector<HTMLElement>('.ant-splitter-bar-collapse-bar-start');
      expect(btn).toBeInTheDocument();
      return btn as HTMLElement;
    });
    fireEvent.click(expandBtn);

    await waitFor(() => {
      expect(sidebarPanel).not.toHaveClass('ant-splitter-panel-hidden');
      expect(sidebarPanel?.style.flexBasis).toBe('300px');
    });
    expect(screen.getByTestId('sidebar-state')).toBeVisible();
  });

  it('updates sidebar width when dragging the splitter separator bar', async () => {
    const {container} = renderWithPlatform(
      <ResizableSidebar defaultWidth={320} sidebar={<div>右侧面板</div>}>
        <div>左侧内容</div>
      </ResizableSidebar>,
    );

    const sidebarPanel = container.querySelector<HTMLElement>('.sp-resizable-sidebar-panel');
    const dragger = screen.getByRole('separator');
    await waitFor(() => {
      expect(sidebarPanel?.style.flexBasis).toBe('320px');
      expect(dragger).toHaveAttribute('aria-disabled', 'false');
    });

    const downEvent = new MouseEvent('mousedown', {bubbles: true, clientX: 680, clientY: 100});
    Object.defineProperty(downEvent, 'pageX', {value: 680});
    Object.defineProperty(downEvent, 'pageY', {value: 100});
    fireEvent(dragger, downEvent);

    const moveEvent = new MouseEvent('mousemove', {bubbles: true, clientX: 600, clientY: 100});
    Object.defineProperty(moveEvent, 'pageX', {value: 600});
    Object.defineProperty(moveEvent, 'pageY', {value: 100});
    fireEvent(window, moveEvent);

    fireEvent(window, new MouseEvent('mouseup', {bubbles: true, clientX: 600, clientY: 100}));

    await waitFor(() => {
      expect(sidebarPanel?.style.flexBasis).toBe('400px');
    });
  });
});
