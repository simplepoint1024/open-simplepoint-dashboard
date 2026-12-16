import {screen} from '@testing-library/react';
import {describe, expect, it} from 'vitest';
import {renderWithPlatform} from '../__tests__/testUtils';
import StatusTag, {type StatusTone} from './index';

describe('StatusTag', () => {
  it('renders semantic status tones with matching Ant Design status classes', () => {
    const cases: Array<{tone: Exclude<StatusTone, 'neutral'>; label: string; expectedClass: string}> = [
      {tone: 'success', label: '已完成', expectedClass: 'ant-tag-success'},
      {tone: 'error', label: '失败', expectedClass: 'ant-tag-error'},
      {tone: 'warning', label: '待处理', expectedClass: 'ant-tag-warning'},
      {tone: 'processing', label: '执行中', expectedClass: 'ant-tag-processing'},
    ];

    for (const {tone, label, expectedClass} of cases) {
      const {unmount} = renderWithPlatform(<StatusTag label={label} tone={tone} />);
      const tag = screen.getByText(label);
      expect(tag).toBeInTheDocument();
      expect(tag).toHaveClass('ant-tag', expectedClass);
      unmount();
    }
  });

  it('renders neutral/unknown/terminal statuses with default appearance and never as processing', () => {
    renderWithPlatform(<StatusTag label="已取消" tone="neutral" />);

    const tag = screen.getByText('已取消');
    expect(tag).toBeInTheDocument();
    expect(tag).toHaveClass('ant-tag');
    expect(tag).not.toHaveClass('ant-tag-processing');
    expect(tag).not.toHaveClass('ant-tag-success');
    expect(tag).not.toHaveClass('ant-tag-error');
    expect(tag).not.toHaveClass('ant-tag-warning');
  });

  it('updates visual semantics when transitioning from processing to a terminal tone', () => {
    const {rerender} = renderWithPlatform(<StatusTag label="运行中" tone="processing" />);

    expect(screen.getByText('运行中')).toHaveClass('ant-tag-processing');

    rerender(<StatusTag label="未知状态" tone="neutral" />);
    const updated = screen.getByText('未知状态');
    expect(updated).not.toHaveClass('ant-tag-processing');

    rerender(<StatusTag label="已终止" tone="error" />);
    expect(screen.getByText('已终止')).toHaveClass('ant-tag-error');
  });
});
