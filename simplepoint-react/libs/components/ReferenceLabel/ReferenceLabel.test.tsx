import {screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import ReferenceLabel from './index';
import {projectedReference, referenceLabelFor} from './model';

describe('ReferenceLabel model helpers', () => {
  it('accepts exact matching projection and rejects masked, mismatched, or oversized inputs', () => {
    expect(projectedReference('user-1', {id: 'user-1', label: '张三'})).toEqual({
      id: 'user-1',
      label: '张三',
    });
    expect(projectedReference('user-1', {id: 'user-1', label: null})).toEqual({
      id: 'user-1',
      label: null,
    });
    expect(projectedReference('["a","b"]', {id: '["a","b"]', label: 'A, B'})).toEqual({
      id: '["a","b"]',
      label: 'A, B',
    });

    // Masked / mismatched / empty / invalid labels must be rejected
    expect(projectedReference('***', {id: '***', label: 'Secret'})).toBeUndefined();
    expect(projectedReference('user-1', {id: 'user-2', label: '李四'})).toBeUndefined();
    expect(projectedReference('user-1', {id: 'user-1', label: '   '})).toBeUndefined();
    expect(projectedReference('user-1', {id: 'user-1', label: 'x'.repeat(257)})).toBeUndefined();
    expect(projectedReference('a'.repeat(65), {id: 'a'.repeat(65), label: 'TooLongId'})).toBeUndefined();
  });

  it('reads own top-level projection map properties and ignores inherited prototype keys', () => {
    const record = {
      _referenceLabels: {
        ownerId: {id: 'u-1', label: '王五'},
      },
    };
    expect(referenceLabelFor(record, '_referenceLabels', 'ownerId')).toEqual({id: 'u-1', label: '王五'});
    expect(referenceLabelFor(record, '_referenceLabels', 'toString')).toBeUndefined();
    expect(referenceLabelFor(record, 'toString', 'ownerId')).toBeUndefined();
    expect(referenceLabelFor(null, '_referenceLabels', 'ownerId')).toBeUndefined();
  });
});

describe('ReferenceLabel component', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    restoreI18n();
  });

  it('renders resolved projection label and shows underlying id in tooltip on hover', async () => {
    const user = userEvent.setup();
    renderWithPlatform(<ReferenceLabel value="dept-42" projection={{id: 'dept-42', label: '研发中心'}} />);

    const labelEl = screen.getByText('研发中心');
    expect(labelEl).toBeInTheDocument();

    await user.hover(labelEl);
    await waitFor(() => {
      expect(screen.getByRole('tooltip')).toHaveTextContent('dept-42');
    });
  });

  it('renders unavailable fallback when projection exists with null label', async () => {
    const user = userEvent.setup();
    renderWithPlatform(<ReferenceLabel value="dept-deleted" projection={{id: 'dept-deleted', label: null}} />);

    const fallbackEl = screen.getByText('名称不可用');
    expect(fallbackEl).toBeInTheDocument();

    await user.hover(fallbackEl);
    await waitFor(() => {
      expect(screen.getByRole('tooltip')).toHaveTextContent('dept-deleted');
    });
  });

  it('renders raw value when projection is missing or mismatched, and dash for empty values', () => {
    const {rerender} = renderWithPlatform(
      <ReferenceLabel value="raw-id-99" projection={{id: 'other-id', label: 'Wrong'}} />,
    );
    expect(screen.getByText('raw-id-99')).toBeInTheDocument();

    rerender(<ReferenceLabel value="" projection={undefined} />);
    expect(screen.getByText('—')).toBeInTheDocument();

    rerender(<ReferenceLabel value={null} projection={undefined} />);
    expect(screen.getByText('—')).toBeInTheDocument();

    rerender(<ReferenceLabel value={undefined} projection={undefined} />);
    expect(screen.getByText('—')).toBeInTheDocument();
  });
});
