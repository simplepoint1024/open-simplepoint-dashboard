import {useEffect, useMemo} from 'react';
import {Alert, App, Descriptions, Divider, Typography, version as antdVersion} from 'antd';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useI18n} from '@/layouts/i18n/useI18n';
import {useAppearance} from '@/appearance/useAppearance';
import AppearancePresetWidget from './AppearancePresetWidget';
import hostPackage from '../../../package.json';
import './index.css';

const optionRow = {'ui:classNames': 'settings-option'};
const appearanceUi = {preset: {'ui:widget': AppearancePresetWidget, 'ui:label': false}, mode: optionRow, size: optionRow};
const languageUi = {language: optionRow};
const settingsFormContext = {rowGutter: 0};

export function Settings() {
  const {t, languages = [], locale, setLocale, ensure} = useI18n();
  const {message} = App.useApp();
  const {appearance, updateAppearance, resetAppearance, failed, retry} = useAppearance();
  usePageRetention(true, false);
  useEffect(() => {void ensure(['settings', 'table']);}, [ensure, locale]);
  const appearanceSchema = useMemo(() => ({type: 'object' as const, properties: {
    preset: {type: 'string' as const, title: t('settings.preset', '界面风格'), oneOf: [
      {const: 'classic', title: t('settings.classic', '经典')},
      {const: 'google', title: t('settings.google', 'Google 风格')},
    ]},
    mode: {type: 'string' as const, title: t('settings.theme', '明暗模式'), default: 'light', oneOf: [
      {const: 'light', title: t('settings.light')}, {const: 'dark', title: t('settings.dark')},
      {const: 'system', title: t('settings.system')},
    ]},
    size: {type: 'string' as const, title: t('settings.size', '界面尺寸'), default: 'middle', oneOf: [
      {const: 'small', title: t('size.small')}, {const: 'middle', title: t('size.middle')}, {const: 'large', title: t('size.large')},
    ]},
  }}), [t]);
  const languageSchema = useMemo(() => ({type: 'object' as const, properties: {
    language: {type: 'string' as const, title: t('settings.language'),
      oneOf: languages.map(language => ({const: language.code, title: language.name}))},
  }}), [languages, t]);
  return <div className="settings-page"><div className="settings-content">
    <section className="settings-form"><Typography.Title level={5}>{t('settings.appearance')}</Typography.Title>
      <SForm hideSubmit schema={appearanceSchema} uiSchema={appearanceUi} formContext={settingsFormContext} formData={appearance}
        onChange={({formData}) => {
          if (formData.preset !== appearance.preset) updateAppearance({preset: formData.preset});
          else if (formData.mode !== appearance.mode) updateAppearance({mode: formData.mode});
          else if (formData.size !== appearance.size) updateAppearance({size: formData.size});
        }}/>
      {failed && <Alert type="warning" showIcon role="alert" title={t('settings.appearanceSyncFailed', '外观设置暂未同步到账号')}
        action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'retry', sort: 0, icon: 'ReloadOutlined',
          text: t('action.retry', '重试'), onClick: retry}]}/>}/>}
      <TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'resetAppearance', sort: 0, icon: 'ReloadOutlined',
        text: t('action.reset'), onClick: resetAppearance}]}/>
    </section>
    <Divider/>
    <section className="settings-form"><Typography.Title level={5}>{t('settings.i18n')}</Typography.Title>
      <SForm hideSubmit schema={languageSchema} uiSchema={languageUi} formContext={settingsFormContext} formData={{language: locale}} onChange={event => {
        const next = event.formData?.language;
        if (next && next !== locale && languages.some(language => language.code === next)) {
          setLocale(next); message.success(t('settings.langUpdated'));
        }
      }}/>
      <TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'resetLanguage', sort: 0,
        text: t('action.resetLang'), onClick: () => {setLocale('zh-CN'); message.success(t('settings.resetLangApplied'));}}]}/>
    </section>
    <Divider/>
    <section><Typography.Title level={5}>{t('settings.about')}</Typography.Title>
      <Descriptions size="small" column={2}>
        <Descriptions.Item label={t('about.version')}>{hostPackage.version}</Descriptions.Item>
        <Descriptions.Item label={t('about.license')}>Apache-2.0</Descriptions.Item>
        <Descriptions.Item label={t('about.ui')}>Ant Design {antdVersion}</Descriptions.Item>
      </Descriptions>
    </section>
  </div></div>;
}
