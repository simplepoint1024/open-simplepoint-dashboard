import {screen, waitFor, within} from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import {useState} from 'react';
import {afterEach, beforeEach, describe, expect, it, vi} from 'vitest';
import type {LocalizedText as LocalizedValue} from '@simplepoint/shared/i18n/localizedText';
import {installTestI18n, renderWithPlatform} from '../__tests__/testUtils';
import LocalizedText, {type LanguageOption, type LocalizedTextProps} from './index';

const languages: LanguageOption[] = [
  {code: 'zh-CN', name: '简体中文'},
  {code: 'en-US', name: 'English'},
  {code: 'ja-JP', name: '日本語'},
];

function ControlledLocalizedText({
  initialValue,
  onChangeSpy,
  ...rest
}: Omit<LocalizedTextProps, 'value' | 'onChange'> & {
  initialValue: LocalizedValue;
  onChangeSpy?: (next: LocalizedValue) => void;
}) {
  const [value, setValue] = useState<LocalizedValue>(initialValue);
  return (
    <LocalizedText
      {...rest}
      value={value}
      onChange={next => {
        setValue(next);
        onChangeSpy?.(next);
      }}
    />
  );
}

describe('LocalizedText', () => {
  let restoreI18n: () => void;

  beforeEach(() => {
    restoreI18n = installTestI18n();
  });

  afterEach(() => {
    restoreI18n();
  });

  it('renders current locale input, language tag, and updates localized value on inline editing', async () => {
    const user = userEvent.setup();
    const onChangeSpy = vi.fn();

    renderWithPlatform(
      <ControlledLocalizedText
        title="应用名称"
        locale="zh-CN"
        languages={languages}
        initialValue={{
          defaultValue: '人事系统',
          defaultLocale: 'zh-CN',
          translations: {'zh-CN': '人事系统', 'en-US': 'HR System'},
        }}
        onChangeSpy={onChangeSpy}
      />,
    );

    const input = screen.getByRole('textbox', {name: '应用名称 · 简体中文'});
    expect(input).toHaveValue('人事系统');
    expect(screen.getByText('简体中文')).toBeInTheDocument();

    await user.clear(input);
    await user.type(input, '人力平台');

    expect(input).toHaveValue('人力平台');
    expect(onChangeSpy).toHaveBeenLastCalledWith({
      defaultValue: '人力平台',
      defaultLocale: 'zh-CN',
      translations: {'zh-CN': '人力平台', 'en-US': 'HR System'},
    });
  });

  it('renders a textarea when multiline is true', () => {
    renderWithPlatform(
      <ControlledLocalizedText
        title="说明"
        locale="zh-CN"
        languages={languages}
        multiline
        initialValue={{
          defaultValue: '多行描述',
          defaultLocale: 'zh-CN',
          translations: {'zh-CN': '多行描述'},
        }}
      />,
    );

    const textarea = screen.getByRole('textbox', {name: '说明 · 简体中文'});
    expect(textarea.tagName).toBe('TEXTAREA');
    expect(textarea).toHaveValue('多行描述');
  });

  it('opens drawer to edit translations and restores opening snapshot on cancel', async () => {
    const user = userEvent.setup();
    const initial: LocalizedValue = {
      defaultValue: '工单中心',
      defaultLocale: 'zh-CN',
      translations: {'zh-CN': '工单中心', 'en-US': 'Ticket Center'},
    };

    renderWithPlatform(
      <ControlledLocalizedText
        title="模块名称"
        locale="zh-CN"
        languages={languages}
        initialValue={initial}
      />,
    );

    await user.click(screen.getByRole('button', {name: '多语言设置'}));

    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).getByText('多语言设置 · 模块名称')).toBeInTheDocument();

    // Edit English translation inside drawer
    const enInput = within(drawer).getByRole('textbox', {name: '模块名称 · English'});
    expect(enInput).toHaveValue('Ticket Center');
    await user.clear(enInput);
    await user.type(enInput, 'Helpdesk Hub');
    expect(enInput).toHaveValue('Helpdesk Hub');

    // Cancel must restore the exact opening snapshot
    await user.click(within(drawer).getByRole('button', {name: /取\s*消/}));

    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });

    // Reopen drawer and verify English translation was restored to Ticket Center
    await user.click(screen.getByRole('button', {name: '多语言设置'}));
    const reopened = await waitFor(() => screen.getByRole('dialog'));
    expect(within(reopened).getByRole('textbox', {name: '模块名称 · English'})).toHaveValue('Ticket Center');
  });

  it('commits edits on done, restores inherited translation, validates blank values, and handles retry', async () => {
    const user = userEvent.setup();
    const onRetry = vi.fn();
    const onLanguagesChange = vi.fn();
    const onChangeSpy = vi.fn();

    renderWithPlatform(
      <ControlledLocalizedText
        title="菜单名称"
        locale="en-US"
        scope="TENANT"
        languages={languages}
        inherited={{'en-US': 'Platform Portal'}}
        error="加载多语言失败"
        onRetry={onRetry}
        onLanguagesChange={onLanguagesChange}
        onChangeSpy={onChangeSpy}
        initialValue={{
          defaultValue: '工作台',
          defaultLocale: 'zh-CN',
          translations: {'zh-CN': '工作台', 'en-US': 'Custom Portal'},
        }}
      />,
    );

    expect(onLanguagesChange).toHaveBeenCalledWith(['en-US', 'zh-CN']);

    await user.click(screen.getByRole('button', {name: '多语言设置'}));
    const drawer = await waitFor(() => screen.getByRole('dialog'));

    // Error alert and retry action
    expect(within(drawer).getByText('加载多语言失败')).toBeInTheDocument();
    await user.click(within(drawer).getByRole('button', {name: /重\s*试/}));
    expect(onRetry).toHaveBeenCalledTimes(1);

    // Tenant custom source label is displayed
    expect(within(drawer).getAllByText('租户自定义').length).toBeGreaterThanOrEqual(1);

    // Click restore inherited on active en-US row -> falls back to platform inherited value
    await user.click(within(drawer).getByRole('button', {name: /恢复继承/}));
    expect(within(drawer).getByRole('textbox', {name: '菜单名称 · English'})).toHaveValue('Platform Portal');
    expect(within(drawer).getByText('平台继承')).toBeInTheDocument();

    // Adding a new language from the Select catalog adds a row and notifies onLanguagesChange
    const addLangSelect = within(drawer).getByRole('combobox', {name: '添加语言'});
    await user.click(addLangSelect);
    const jaOption = await waitFor(() => screen.getByText('日本語 (ja-JP)'));
    await user.click(jaOption);
    await waitFor(() => {
      expect(within(drawer).getByRole('textbox', {name: '菜单名称 · 日本語'})).toBeInTheDocument();
    });
    expect(onLanguagesChange).toHaveBeenCalledWith(['en-US', 'ja-JP', 'zh-CN']);

    // Clearing default locale text triggers invalid alert and disables Done
    const zhInput = within(drawer).getByRole('textbox', {name: '菜单名称 · 简体中文'});
    await user.clear(zhInput);
    expect(
      within(drawer).getByText('请填写有效的默认名称与译文，并检查字符长度和语言数量'),
    ).toBeInTheDocument();
    expect(within(drawer).getByRole('button', {name: /完\s*成/})).toBeDisabled();

    // Fixing text re-enables Done and commits changes
    await user.type(zhInput, '新工作台');
    const doneBtn = within(drawer).getByRole('button', {name: /完\s*成/});
    expect(doneBtn).toBeEnabled();
    await user.click(doneBtn);

    await waitFor(() => {
      expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    });
    expect(onChangeSpy).toHaveBeenLastCalledWith({
      defaultValue: '新工作台',
      defaultLocale: 'zh-CN',
      translations: {'zh-CN': '新工作台'},
    });
  });

  it('respects readOnly and disabled modes by preventing edits and drawer mutations', async () => {
    const user = userEvent.setup();
    const onChangeSpy = vi.fn();

    const {rerender} = renderWithPlatform(
      <LocalizedText
        title="只读名称"
        locale="zh-CN"
        languages={languages}
        readOnly
        value={{defaultValue: '锁定项', defaultLocale: 'zh-CN', translations: {'zh-CN': '锁定项'}}}
        onChange={onChangeSpy}
      />,
    );

    const input = screen.getByRole('textbox', {name: '只读名称 · 简体中文'});
    expect(input).toHaveAttribute('readonly');
    await user.type(input, '改动');
    expect(onChangeSpy).not.toHaveBeenCalled();

    // Opening drawer in readOnly mode still works for inspection, without add-language selector or inherit actions
    await user.click(screen.getByRole('button', {name: '多语言设置'}));
    const drawer = await waitFor(() => screen.getByRole('dialog'));
    expect(within(drawer).queryByLabelText('添加语言')).not.toBeInTheDocument();
    expect(within(drawer).queryByRole('button', {name: /使用默认名称/})).not.toBeInTheDocument();

    // Disabled mode disables the translate trigger button completely
    rerender(
      <LocalizedText
        title="只读名称"
        locale="zh-CN"
        languages={languages}
        disabled
        value={{defaultValue: '锁定项', defaultLocale: 'zh-CN', translations: {'zh-CN': '锁定项'}}}
        onChange={onChangeSpy}
      />,
    );

    expect(screen.getByRole('button', {name: '多语言设置'})).toBeDisabled();
  });
});
