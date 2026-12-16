import '@testing-library/jest-dom/vitest';
import {render, screen} from '@testing-library/react';
import {useContext} from 'react';
import {describe, expect, it, vi} from 'vitest';
import {LoadingContext} from './context.ts';

function LoadingConsumer() {
  const startLoading = useContext(LoadingContext);
  if (!startLoading) {
    return <span data-testid="state">no-provider</span>;
  }
  const stop = startLoading();
  stop();
  return <span data-testid="state">provider-active</span>;
}

describe('LoadingContext', () => {
  it('defaults to null when rendered outside a provider', () => {
    render(<LoadingConsumer />);
    expect(screen.getByTestId('state')).toHaveTextContent('no-provider');
  });

  it('propagates the loading start/stop callback across provider boundaries', () => {
    const stop = vi.fn();
    const start = vi.fn(() => stop);

    render(
      <LoadingContext.Provider value={start}>
        <LoadingConsumer />
      </LoadingContext.Provider>,
    );

    expect(screen.getByTestId('state')).toHaveTextContent('provider-active');
    expect(start).toHaveBeenCalledTimes(1);
    expect(stop).toHaveBeenCalledTimes(1);
  });
});
