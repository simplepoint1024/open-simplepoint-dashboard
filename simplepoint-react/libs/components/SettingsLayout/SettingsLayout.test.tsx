import {screen} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {describe, expect, it, vi} from 'vitest';
import {renderWithPlatform} from '../__tests__/testUtils';
import SettingsLayout, {type SettingsSection} from './index';

type SectionKey = 'profile' | 'security' | 'billing';

const sections: readonly SettingsSection<SectionKey>[] = [
  {key: 'profile', label: '基本资料', icon: <span data-testid="icon-profile">P</span>},
  {key: 'security', label: '安全设置', icon: <span data-testid="icon-security">S</span>},
  {key: 'billing', label: '账单管理', icon: <span data-testid="icon-billing">B</span>, disabled: true},
];

describe('SettingsLayout', () => {
  it('renders identity, navigation sections, active aria-current, and main content pane', () => {
    const {container} = renderWithPlatform(
      <SettingsLayout
        label="账号设置"
        className="custom-settings"
        identity={<div data-testid="identity-card">管理员</div>}
        sections={sections}
        activeKey="profile"
        onChange={vi.fn()}
      >
        <div>基本资料表单内容</div>
      </SettingsLayout>,
    );

    expect(container.querySelector('.sp-settings-layout.custom-settings')).toBeInTheDocument();
    expect(screen.getByTestId('identity-card')).toHaveTextContent('管理员');
    expect(screen.getByRole('complementary', {name: '账号设置'})).toBeInTheDocument();
    expect(screen.getByRole('navigation', {name: '账号设置'})).toBeInTheDocument();

    const profileBtn = screen.getByRole('button', {name: /基本资料/});
    const securityBtn = screen.getByRole('button', {name: /安全设置/});
    const billingBtn = screen.getByRole('button', {name: /账单管理/});

    expect(profileBtn).toHaveAttribute('aria-current', 'page');
    expect(securityBtn).not.toHaveAttribute('aria-current');
    expect(billingBtn).toBeDisabled();

    const main = screen.getByRole('main', {name: '基本资料'});
    expect(main).toHaveTextContent('基本资料表单内容');
  });

  it('switches sections on click and ignores disabled sections', async () => {
    const user = userEvent.setup();
    const onChange = vi.fn();

    renderWithPlatform(
      <SettingsLayout
        label="工作空间设置"
        identity={<span>Acme</span>}
        sections={sections}
        activeKey="profile"
        onChange={onChange}
      >
        <div>Content</div>
      </SettingsLayout>,
    );

    await user.click(screen.getByRole('button', {name: /安全设置/}));
    expect(onChange).toHaveBeenCalledTimes(1);
    expect(onChange).toHaveBeenCalledWith('security');

    await user.click(screen.getByRole('button', {name: /账单管理/}));
    expect(onChange).toHaveBeenCalledTimes(1);
  });

  it('falls back to layout label for main aria-label when activeKey is not in sections', () => {
    renderWithPlatform(
      <SettingsLayout
        label="系统配置"
        identity={null}
        sections={sections}
        activeKey={'unknown' as SectionKey}
        onChange={vi.fn()}
      >
        <div>回退内容</div>
      </SettingsLayout>,
    );

    expect(screen.getByRole('main', {name: '系统配置'})).toHaveTextContent('回退内容');
  });
});
