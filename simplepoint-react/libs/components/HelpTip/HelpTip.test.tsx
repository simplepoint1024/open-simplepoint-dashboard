import {fireEvent, screen, waitFor} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {afterEach, beforeEach, describe, expect, it} from 'vitest';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import HelpTip from './index';

describe('HelpTip', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    restoreI18n();
  });

  it('renders an accessible focusable help trigger with default localized aria-label', () => {
    renderWithPlatform(<HelpTip>字段说明</HelpTip>);

    const trigger = screen.getByRole('img', {name: '帮助'});
    expect(trigger).toBeInTheDocument();
    expect(trigger).toHaveAttribute('tabindex', '0');
  });

  it('uses translated i18n aria-label when available', () => {
    restoreI18n();
    restoreI18n = installTestI18n({locale: 'en-US', messages: {'table.help': 'Contextual Help'}});

    renderWithPlatform(<HelpTip>Detailed explanation</HelpTip>);

    expect(screen.getByRole('img', {name: 'Contextual Help'})).toBeInTheDocument();
  });

  it('reveals tooltip content on hover, keyboard focus, and click', async () => {
    const user = userEvent.setup();
    renderWithPlatform(<HelpTip>用于配置数据过滤规则</HelpTip>);

    const trigger = screen.getByRole('img', {name: '帮助'});

    await user.hover(trigger);
    await waitFor(() => {
      expect(screen.getByRole('tooltip')).toHaveTextContent('用于配置数据过滤规则');
    });

    await user.unhover(trigger);
    fireEvent.focus(trigger);
    await waitFor(() => {
      expect(screen.getByRole('tooltip')).toHaveTextContent('用于配置数据过滤规则');
    });

    fireEvent.blur(trigger);
    await user.click(trigger);
    await waitFor(() => {
      expect(screen.getByRole('tooltip')).toHaveTextContent('用于配置数据过滤规则');
    });
  });

  it('renders rich ReactNode tooltip content without crashing', async () => {
    const user = userEvent.setup();
    renderWithPlatform(
      <HelpTip>
        <div>
          <strong>提示：</strong>
          <span>支持多条件组合</span>
        </div>
      </HelpTip>,
    );

    await user.click(screen.getByRole('img', {name: '帮助'}));
    await waitFor(() => {
      const tooltip = screen.getByRole('tooltip');
      expect(tooltip).toHaveTextContent('提示：支持多条件组合');
    });
  });

  it('renders icon safely and does not display a tooltip when content is empty', async () => {
    const user = userEvent.setup();
    renderWithPlatform(<HelpTip>{null}</HelpTip>);

    const trigger = screen.getByRole('img', {name: '帮助'});
    expect(trigger).toBeInTheDocument();

    await user.click(trigger);
    expect(screen.queryByRole('tooltip')).not.toBeInTheDocument();
  });
});
