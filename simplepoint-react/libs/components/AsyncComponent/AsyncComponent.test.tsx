import {screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {createRef, forwardRef, type ReactNode} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import {asyncComponent} from './index';
import {componentResource} from './resource';

interface GreetingProps {
  name: string;
}

const Greeting = forwardRef<HTMLDivElement, GreetingProps>(function Greeting({name}, ref) {
  return (
    <div ref={ref} data-testid="greeting">
      Hello, {name}!
    </div>
  );
});

describe('AsyncComponent', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    restoreI18n();
  });

  it('deduplicates concurrent loads, caches resolved modules, and permits fresh retries after rejection', async () => {
    let attempts = 0;
    const loader = vi.fn(async () => {
      attempts += 1;
      if (attempts === 1) {
        throw new Error('network error');
      }
      return {default: Greeting};
    });

    const resource = componentResource(loader);
    expect(resource.current()).toBeUndefined();

    // First attempt fails and does not cache the failure
    await expect(resource.load()).rejects.toThrow('network error');
    expect(resource.current()).toBeUndefined();

    // Concurrent calls on second attempt share the same in-flight promise
    const [first, second] = await Promise.all([resource.load(), resource.load()]);
    expect(first).toBe(Greeting);
    expect(second).toBe(Greeting);
    expect(loader).toHaveBeenCalledTimes(2);
    expect(resource.current()).toBe(Greeting);

    // Subsequent calls return cached module without calling loader again
    const cached = await resource.load();
    expect(cached).toBe(Greeting);
    expect(loader).toHaveBeenCalledTimes(2);
  });

  it('shows loading fallback, then renders lazy component and forwards props and ref', async () => {
    let resolveLoader: ((module: {default: typeof Greeting}) => void) | undefined;
    const loader = vi.fn(
      () =>
        new Promise<{default: typeof Greeting}>(resolve => {
          resolveLoader = resolve;
        }),
    );

    const LazyGreeting = asyncComponent(loader);
    const divRef = createRef<HTMLDivElement>();

    const {container} = renderWithPlatform(<LazyGreeting ref={divRef} name="SimplePoint" />);

    expect(container.querySelector('.ant-spin')).toBeInTheDocument();
    expect(screen.queryByTestId('greeting')).not.toBeInTheDocument();

    await waitFor(() => {
      expect(loader).toHaveBeenCalledTimes(1);
    });
    resolveLoader?.({default: Greeting});

    await waitFor(() => {
      expect(screen.getByTestId('greeting')).toHaveTextContent('Hello, SimplePoint!');
    });
    expect(divRef.current).toBe(screen.getByTestId('greeting'));
  });

  it('renders error alert on failure, wraps fallback via renderFallback, and recovers on retry click', async () => {
    const user = userEvent.setup();
    const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});

    let shouldFail = true;
    const loader = vi.fn(async () => {
      if (shouldFail) {
        throw new Error('ChunkLoadError');
      }
      return {default: Greeting};
    });

    const renderFallback = (content: ReactNode, props: GreetingProps) => (
      <section data-testid="custom-fallback" data-target={props.name}>
        {content}
      </section>
    );

    const LazyGreeting = asyncComponent(loader, renderFallback);
    renderWithPlatform(<LazyGreeting name="Dashboard" />);

    await waitFor(() => {
      expect(screen.getByText('加载失败')).toBeInTheDocument();
    });

    expect(screen.getByTestId('custom-fallback')).toHaveAttribute('data-target', 'Dashboard');
    expect(warnSpy).toHaveBeenCalled();

    // Retry succeeds and recovers cleanly
    shouldFail = false;
    await user.click(screen.getByRole('button', {name: /重试/}));

    await waitFor(() => {
      expect(screen.getByTestId('greeting')).toHaveTextContent('Hello, Dashboard!');
    });
    expect(loader).toHaveBeenCalledTimes(2);
    expect(screen.queryByText('加载失败')).not.toBeInTheDocument();
  });
});
