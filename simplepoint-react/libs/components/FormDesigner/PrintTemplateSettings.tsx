import {useEffect, useMemo, useRef, useState} from 'react';
import {Alert, App, Input, Space, Tag, Typography} from 'antd';
import type {RJSFSchema, UiSchema} from '@rjsf/utils';
import {request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import SForm from '../SForm/Lazy';
import HelpTip from '../HelpTip';
import TableActions from '../Table/Actions';
import type {DesignDocument, FormPrintTemplate} from './contracts';
import {designerFormContext} from './presentation';
import {
  codePointLength,
  DEFAULT_PRINT_TEMPLATE,
  DEFAULT_SIGNATURE_PRESET,
  isValidLogoObjectId,
  PRINT_FOOTER_NOTE_MAX,
  PRINT_HEADER_TITLE_MAX,
  PRINT_SIGNATURE_LABEL_MAX,
  PRINT_SIGNATURE_MAX_COUNT,
  PRINT_SUBTITLE_MAX,
  PRINT_WATERMARK_MAX,
  updateDocumentPrintTemplate,
  validatePrintTemplate,
} from './printTemplate';
import {generateQrCode} from '../FormRuntime/qrCode';

type Props = {
  document: DesignDocument;
  disabled: boolean;
  onChange: (value: DesignDocument) => boolean;
};

type FormValues = {
  enabled: boolean;
  paperSize: 'A4' | 'LETTER';
  orientation: 'PORTRAIT' | 'LANDSCAPE';
  headerTitle?: string;
  subtitle?: string;
  showQrCode: boolean;
  watermarkText?: string;
  footerNote?: string;
  hiddenFieldIds?: string[];
};

const MAX_LOGO_UPLOAD_BYTES = 5 * 1024 * 1024;
const PREVIEW_QR = generateQrCode('https://simplepoint.local/#/app/runtime/preview/sample?recordId=REC-001');

export default function PrintTemplateSettings({document, disabled, onChange}: Props) {
  const {t} = useI18n();
  const {message} = App.useApp();
  const logoInputRef = useRef<HTMLInputElement>(null);

  const currentTemplate = useMemo<FormPrintTemplate>(
    () => ({...DEFAULT_PRINT_TEMPLATE, ...(document.printTemplate ?? {})}),
    [document.printTemplate],
  );
  const validFieldIds = useMemo(() => new Set(document.fields.map((field) => field.fieldId)), [document.fields]);

  const [logoDraft, setLogoDraft] = useState(currentTemplate.logoObjectId ?? '');
  const [logoError, setLogoError] = useState('');
  const [uploadingLogo, setUploadingLogo] = useState(false);
  const [signatureInput, setSignatureInput] = useState('');
  const [signatureError, setSignatureError] = useState('');
  const [formError, setFormError] = useState('');

  useEffect(() => {
    setLogoDraft(document.printTemplate?.logoObjectId ?? '');
    setLogoError('');
  }, [document.printTemplate?.logoObjectId]);

  const commitTemplate = (next: FormPrintTemplate) => {
    if (disabled) return false;
    const issues = validatePrintTemplate(next, validFieldIds);
    if (issues.length > 0) {
      setFormError(t('app.designer.print.invalidSettings', '打印模板配置超出允许范围，请检查输入长度或字段选择。'));
      return false;
    }
    setFormError('');
    return onChange(updateDocumentPrintTemplate(document, next));
  };

  const fieldOptions = useMemo(
    () => document.fields.map((field) => ({const: field.fieldId, title: field.label})),
    [document.fields],
  );

  const schema: RJSFSchema = useMemo(
    () => ({
      type: 'object',
      properties: {
        enabled: {
          type: 'boolean',
          title: t('app.designer.print.enabled', '启用自定义打印模板'),
        },
        paperSize: {
          type: 'string',
          title: t('app.designer.print.paperSize', '纸张规格'),
          oneOf: [
            {const: 'A4', title: t('app.designer.print.paperA4', 'A4 (210 × 297 mm)')},
            {const: 'LETTER', title: t('app.designer.print.paperLetter', 'Letter (8.5 × 11 in)')},
          ],
        },
        orientation: {
          type: 'string',
          title: t('app.designer.print.orientation', '页面方向'),
          oneOf: [
            {const: 'PORTRAIT', title: t('app.designer.print.portrait', '纵向 (Portrait)')},
            {const: 'LANDSCAPE', title: t('app.designer.print.landscape', '横向 (Landscape)')},
          ],
        },
        headerTitle: {
          type: 'string',
          title: t('app.designer.print.headerTitle', '页眉主标题'),
          maxLength: PRINT_HEADER_TITLE_MAX,
        },
        subtitle: {
          type: 'string',
          title: t('app.designer.print.subtitle', '页眉副标题'),
          maxLength: PRINT_SUBTITLE_MAX,
        },
        showQrCode: {
          type: 'boolean',
          title: t('app.designer.print.showQrCode', '在右上角显示单据核验二维码'),
        },
        watermarkText: {
          type: 'string',
          title: t('app.designer.print.watermark', '斜向水印文字'),
          maxLength: PRINT_WATERMARK_MAX,
        },
        ...(fieldOptions.length > 0
          ? {
              hiddenFieldIds: {
                type: 'array',
                title: t('app.designer.print.hiddenFields', '打印时隐藏的主表字段'),
                uniqueItems: true,
                items: {
                  type: 'string',
                  oneOf: fieldOptions,
                },
              },
            }
          : {}),
        footerNote: {
          type: 'string',
          title: t('app.designer.print.footerNote', '页脚说明文字'),
          maxLength: PRINT_FOOTER_NOTE_MAX,
        },
      },
    }),
    [fieldOptions, t],
  );

  const uiSchema: UiSchema = useMemo(
    () => ({
      headerTitle: {
        'ui:placeholder': t('app.designer.print.headerPlaceholder', '留空时默认使用页面或表单名称'),
      },
      subtitle: {
        'ui:placeholder': t('app.designer.print.subtitlePlaceholder', '例如：财务报销联 / 内部流转联'),
      },
      watermarkText: {
        'ui:placeholder': t('app.designer.print.watermarkPlaceholder', '例如：内部机密 / 仅供归档使用'),
      },
      footerNote: {
        'ui:widget': 'textarea',
        'ui:options': {rows: 3},
        'ui:placeholder': t('app.designer.print.footerPlaceholder', '例如：本单据经电子签批后生效，涂改无效。'),
      },
    }),
    [t],
  );

  const formData: FormValues = {
    enabled: currentTemplate.enabled,
    paperSize: currentTemplate.paperSize,
    orientation: currentTemplate.orientation,
    headerTitle: currentTemplate.headerTitle ?? '',
    subtitle: currentTemplate.subtitle ?? '',
    showQrCode: currentTemplate.showQrCode,
    watermarkText: currentTemplate.watermarkText ?? '',
    footerNote: currentTemplate.footerNote ?? '',
    hiddenFieldIds: currentTemplate.hiddenFieldIds ?? [],
  };

  const applyLogoDraft = (raw: string) => {
    setLogoDraft(raw);
    const trimmed = raw.trim();
    if (!trimmed) {
      setLogoError('');
      commitTemplate({...currentTemplate, logoObjectId: undefined});
      return;
    }
    if (!isValidLogoObjectId(trimmed)) {
      setLogoError(
        t('app.designer.print.logoInvalid', '对象标识仅允许字母、数字及 _ . : -，且不能包含 ..（最长 128 字符）。'),
      );
      return;
    }
    setLogoError('');
    commitTemplate({...currentTemplate, logoObjectId: trimmed});
  };

  const uploadLogo = async (file: File) => {
    if (disabled || uploadingLogo) return;
    if (!file.type.toLowerCase().startsWith('image/')) {
      setLogoError(t('form.image.typeError', '请选择图片文件'));
      return;
    }
    if (file.size === 0 || file.size > MAX_LOGO_UPLOAD_BYTES) {
      setLogoError(t('form.image.sizeError', '图片大小不能超过 {size} MB', {size: 5}));
      return;
    }
    const body = new FormData();
    body.append('file', file);
    body.append('directory', 'images/app-forms');
    body.append('sourceServiceName', 'simplepoint-app-form');
    setUploadingLogo(true);
    setLogoError('');
    try {
      const stored = await request<{id?: string}>('/common/object-storage/upload', {
        method: 'POST',
        body,
        notifyOnError: false,
      });
      if (!stored?.id || !isValidLogoObjectId(stored.id)) {
        throw new Error(t('form.image.invalidResponse', '图片上传响应无效'));
      }
      setLogoDraft(stored.id);
      commitTemplate({...currentTemplate, enabled: true, logoObjectId: stored.id});
      message.success(t('form.image.uploaded', '图片上传成功'));
    } catch (cause) {
      setLogoError(resolveApiErrorMessage(cause, t('form.image.uploadFailed', '图片上传或保存失败，请重试')));
    } finally {
      setUploadingLogo(false);
    }
  };

  const signatureLabels = currentTemplate.signatureLabels ?? [];

  const addSignatureLabel = () => {
    if (disabled) return;
    const trimmed = signatureInput.trim();
    if (!trimmed) {
      setSignatureError(t('app.designer.print.signatureRequired', '请输入签批栏名称'));
      return;
    }
    if (codePointLength(trimmed) > PRINT_SIGNATURE_LABEL_MAX) {
      setSignatureError(
        t('app.designer.print.signatureTooLong', '单个签批栏名称不能超过 {max} 个字符', {
          max: PRINT_SIGNATURE_LABEL_MAX,
        }),
      );
      return;
    }
    if (signatureLabels.length >= PRINT_SIGNATURE_MAX_COUNT) {
      setSignatureError(
        t('app.designer.print.signatureMax', '最多支持配置 {max} 个签批栏', {max: PRINT_SIGNATURE_MAX_COUNT}),
      );
      return;
    }
    setSignatureError('');
    setSignatureInput('');
    commitTemplate({...currentTemplate, signatureLabels: [...signatureLabels, trimmed]});
  };

  const removeSignatureLabel = (index: number) => {
    if (disabled) return;
    setSignatureError('');
    commitTemplate({
      ...currentTemplate,
      signatureLabels: signatureLabels.filter((_, idx) => idx !== index),
    });
  };

  const moveSignatureLabel = (index: number, delta: -1 | 1) => {
    if (disabled) return;
    const target = index + delta;
    if (target < 0 || target >= signatureLabels.length) return;
    const next = [...signatureLabels];
    const [moved] = next.splice(index, 1);
    next.splice(target, 0, moved);
    commitTemplate({...currentTemplate, signatureLabels: next});
  };

  const applySignaturePreset = () => {
    if (disabled) return;
    setSignatureError('');
    commitTemplate({
      ...currentTemplate,
      enabled: true,
      signatureLabels: [...DEFAULT_SIGNATURE_PRESET],
    });
  };

  const hiddenSet = new Set(currentTemplate.hiddenFieldIds ?? []);
  const previewFields = document.fields.filter((field) => !hiddenSet.has(field.fieldId)).slice(0, 6);
  const previewTitle =
    currentTemplate.headerTitle?.trim() || t('app.designer.print.previewDefaultTitle', '企业业务单据');

  return (
    <div className="sp-form-print-settings">
      <div className="sp-form-print-editor">
        <div className="sp-form-print-header-bar">
          <HelpTip>
            {t(
              'app.designer.print.hint',
              '自定义企业打印抬头、纸张方向、水印、核验二维码、签批栏及打印隐藏字段；运行时仍严格遵循角色字段权限。',
            )}
          </HelpTip>
          {document.printTemplate != null && (
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'reset',
                  sort: 0,
                  icon: 'UndoOutlined',
                  text: t('app.designer.print.reset', '恢复默认模板'),
                  disabled: disabled || uploadingLogo,
                },
              ]}
              onButtonEvents={{
                reset: () => {
                  if (!disabled) {
                    setFormError('');
                    setLogoError('');
                    setSignatureError('');
                    onChange(updateDocumentPrintTemplate(document, undefined));
                  }
                },
              }}
            />
          )}
        </div>

        {formError && <Alert type="error" showIcon title={formError} style={{marginBottom: 12}} />}

        <SForm
          hideSubmit
          disabled={disabled}
          formContext={designerFormContext}
          schema={schema}
          uiSchema={uiSchema}
          formData={formData}
          onChange={({formData: raw}, changed) => {
            if (disabled || !changed || !raw) return;
            const values = raw as Partial<FormValues>;
            const next: FormPrintTemplate = {
              ...currentTemplate,
              enabled: Boolean(values.enabled),
              paperSize: values.paperSize === 'LETTER' ? 'LETTER' : 'A4',
              orientation: values.orientation === 'LANDSCAPE' ? 'LANDSCAPE' : 'PORTRAIT',
              headerTitle: typeof values.headerTitle === 'string' ? values.headerTitle : undefined,
              subtitle: typeof values.subtitle === 'string' ? values.subtitle : undefined,
              showQrCode: Boolean(values.showQrCode),
              watermarkText: typeof values.watermarkText === 'string' ? values.watermarkText : undefined,
              footerNote: typeof values.footerNote === 'string' ? values.footerNote : undefined,
              hiddenFieldIds: Array.isArray(values.hiddenFieldIds) ? values.hiddenFieldIds : [],
            };
            commitTemplate(next);
          }}
        />

        <div className="sp-form-print-block">
          <div className="sp-form-print-block-title">{t('app.designer.print.logoLabel', '企业 Logo 对象标识')}</div>
          <Space.Compact style={{width: '100%'}}>
            <Input
              value={logoDraft}
              disabled={disabled || uploadingLogo}
              maxLength={128}
              placeholder={t('app.designer.print.logoPlaceholder', '上传图片或输入对象存储 ID（如 logo-2026.png）')}
              onChange={(event) => applyLogoDraft(event.target.value)}
            />
          </Space.Compact>
          <div className="sp-form-print-block-actions">
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'uploadLogo',
                  sort: 0,
                  icon: 'UploadOutlined',
                  text: t('app.designer.print.uploadLogo', '上传企业 Logo'),
                  loading: uploadingLogo,
                  disabled: disabled || uploadingLogo,
                },
                ...(logoDraft
                  ? [
                      {
                        key: 'clearLogo',
                        sort: 1,
                        icon: 'DeleteOutlined',
                        danger: true,
                        text: t('app.designer.print.clearLogo', '清除 Logo'),
                        disabled: disabled || uploadingLogo,
                      },
                    ]
                  : []),
              ]}
              onButtonEvents={{
                uploadLogo: () => logoInputRef.current?.click(),
                clearLogo: () => applyLogoDraft(''),
              }}
            />
            <input
              ref={logoInputRef}
              type="file"
              hidden
              accept="image/png,image/jpeg,image/webp,image/gif"
              onChange={(event) => {
                const file = event.currentTarget.files?.[0];
                event.currentTarget.value = '';
                if (file) void uploadLogo(file);
              }}
            />
          </div>
          {logoError && (
            <Typography.Text type="danger" role="alert">
              {logoError}
            </Typography.Text>
          )}
        </div>

        <div className="sp-form-print-block">
          <div className="sp-form-print-block-head">
            <span className="sp-form-print-block-title">
              {t('app.designer.print.signatures', '底部签批栏')} ({signatureLabels.length}/{PRINT_SIGNATURE_MAX_COUNT})
            </span>
            {signatureLabels.length === 0 && (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'preset',
                    sort: 0,
                    icon: 'FileTextOutlined',
                    text: t('app.designer.print.usePreset', '填充常用签批栏'),
                    disabled,
                  },
                ]}
                onButtonEvents={{preset: applySignaturePreset}}
              />
            )}
          </div>
          <div className="sp-form-print-signature-input">
            <Input
              value={signatureInput}
              disabled={disabled || signatureLabels.length >= PRINT_SIGNATURE_MAX_COUNT}
              maxLength={PRINT_SIGNATURE_LABEL_MAX}
              placeholder={t('app.designer.print.signaturePlaceholder', '输入签批角色，如：制单人、审核人、批准人')}
              onChange={(event) => {
                setSignatureInput(event.target.value);
                if (signatureError) setSignatureError('');
              }}
              onPressEnter={(event) => {
                event.preventDefault();
                addSignatureLabel();
              }}
            />
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'addSignature',
                  sort: 0,
                  icon: 'PlusOutlined',
                  text: t('app.designer.print.addSignature', '添加'),
                  disabled: disabled || signatureLabels.length >= PRINT_SIGNATURE_MAX_COUNT || !signatureInput.trim(),
                },
              ]}
              onButtonEvents={{addSignature: addSignatureLabel}}
            />
          </div>
          {signatureError && (
            <Typography.Text type="danger" role="alert">
              {signatureError}
            </Typography.Text>
          )}
          {signatureLabels.length > 0 && (
            <div className="sp-form-print-signature-list">
              {signatureLabels.map((item, index) => (
                <div key={`${item}-${index}`} className="sp-form-print-signature-item">
                  <Tag>{`${index + 1}. ${item}`}</Tag>
                  <TableActions
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'up',
                        sort: 0,
                        icon: 'ArrowUpOutlined',
                        iconOnly: true,
                        text: t('app.designer.up', '上移'),
                        disabled: disabled || index === 0,
                      },
                      {
                        key: 'down',
                        sort: 1,
                        icon: 'ArrowDownOutlined',
                        iconOnly: true,
                        text: t('app.designer.down', '下移'),
                        disabled: disabled || index === signatureLabels.length - 1,
                      },
                      {
                        key: 'remove',
                        sort: 2,
                        icon: 'DeleteOutlined',
                        iconOnly: true,
                        danger: true,
                        text: t('table.button.delete', '删除'),
                        disabled,
                      },
                    ]}
                    onButtonEvents={{
                      up: () => moveSignatureLabel(index, -1),
                      down: () => moveSignatureLabel(index, 1),
                      remove: () => removeSignatureLabel(index),
                    }}
                  />
                </div>
              ))}
            </div>
          )}
        </div>
      </div>

      <aside className="sp-form-print-preview-pane">
        <div className="sp-form-print-preview-meta">
          <Typography.Text strong>{t('app.designer.print.previewTitle', '版面效果示意')}</Typography.Text>
          <Space size={6}>
            <Tag color={currentTemplate.enabled ? 'blue' : 'default'}>
              {currentTemplate.enabled
                ? t('app.designer.print.stateEnabled', '已启用')
                : t('app.designer.print.stateDefault', '默认样式')}
            </Tag>
            <Tag>
              {currentTemplate.paperSize} ·{' '}
              {currentTemplate.orientation === 'LANDSCAPE'
                ? t('app.print.orientation.landscape', '横向')
                : t('app.print.orientation.portrait', '纵向')}
            </Tag>
          </Space>
        </div>

        <div
          className={`sp-form-print-mini-sheet${currentTemplate.orientation === 'LANDSCAPE' ? ' is-landscape' : ''}${currentTemplate.enabled ? '' : ' is-muted'}`}
        >
          {currentTemplate.enabled && currentTemplate.watermarkText?.trim() && (
            <div className="sp-form-print-mini-watermark" aria-hidden="true">
              {currentTemplate.watermarkText.trim()}
            </div>
          )}
          <div className="sp-form-print-mini-header">
            <div className="sp-form-print-mini-brand">
              {currentTemplate.enabled && currentTemplate.logoObjectId && (
                <div className="sp-form-print-mini-logo">LOGO</div>
              )}
              <div>
                <div className="sp-form-print-mini-title">
                  {currentTemplate.enabled ? previewTitle : t('app.designer.print.previewDefaultTitle', '企业业务单据')}
                </div>
                {currentTemplate.enabled && currentTemplate.subtitle?.trim() && (
                  <div className="sp-form-print-mini-sub">{currentTemplate.subtitle.trim()}</div>
                )}
              </div>
            </div>
            {currentTemplate.enabled && currentTemplate.showQrCode && (
              <svg
                className="sp-form-print-mini-qr"
                viewBox={`-2 -2 ${PREVIEW_QR.size + 4} ${PREVIEW_QR.size + 4}`}
                width={42}
                height={42}
                aria-hidden="true"
              >
                <rect x={-2} y={-2} width={PREVIEW_QR.size + 4} height={PREVIEW_QR.size + 4} fill="#ffffff" />
                <path d={PREVIEW_QR.svgPath} fill="#111827" shapeRendering="crispEdges" />
              </svg>
            )}
          </div>

          <div className="sp-form-print-mini-grid">
            {previewFields.length > 0 ? (
              previewFields.map((field) => (
                <div key={field.fieldId} className="sp-form-print-mini-cell">
                  <span>{field.label}</span>
                  <span className="sp-form-print-mini-bar" />
                </div>
              ))
            ) : (
              <div className="sp-form-print-mini-empty">
                {t('app.designer.print.previewNoFields', '暂无可打印字段')}
              </div>
            )}
          </div>
          {hiddenSet.size > 0 && currentTemplate.enabled && (
            <div className="sp-form-print-mini-hidden-hint">
              {t('app.designer.print.previewHiddenCount', '已隐藏 {count} 个主表字段', {count: hiddenSet.size})}
            </div>
          )}

          {currentTemplate.enabled && signatureLabels.length > 0 && (
            <div
              className="sp-form-print-mini-signatures"
              style={{gridTemplateColumns: `repeat(${Math.min(signatureLabels.length, 4)}, minmax(0, 1fr))`}}
            >
              {signatureLabels.map((label, index) => (
                <div key={`${label}-${index}`} className="sp-form-print-mini-sig">
                  <div>{label}</div>
                  <div className="sp-form-print-mini-sig-line" />
                </div>
              ))}
            </div>
          )}

          {currentTemplate.enabled && currentTemplate.footerNote?.trim() && (
            <div className="sp-form-print-mini-note">{currentTemplate.footerNote.trim()}</div>
          )}
        </div>
      </aside>
    </div>
  );
}
