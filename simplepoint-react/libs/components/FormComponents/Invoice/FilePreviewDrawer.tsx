import {isHttpError, request, resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, Empty, Image, Space, Spin, Typography} from 'antd';
import {useEffect, useState} from 'react';
import ResourceDrawer from '../../ResourceDrawer';
import TableActions from '../../Table/Actions';
import {getInvoiceFileUrl} from './model';

export interface InvoiceFilePreviewDrawerProps {
  open: boolean;
  invoiceId?: string | null;
  title?: string | null;
  onClose: () => void;
}

interface LoadedFileState {
  fileName: string;
  contentType: string;
  blobUrl: string;
  textPreview?: string | null;
  fileSize: number;
}

function parseFileNameFromDisposition(disposition: string | null, fallback: string): string {
  if (!disposition) return fallback;
  const utf8Match = /filename\*=UTF-8''([^;\r\n]+)/i.exec(disposition);
  if (utf8Match?.[1]) {
    try {
      return decodeURIComponent(utf8Match[1]);
    } catch {
      return utf8Match[1];
    }
  }
  const plainMatch = /filename="?([^";\r\n]+)"?/i.exec(disposition);
  return plainMatch?.[1]?.trim() || fallback;
}

/**
 * Authorized original invoice document preview & download drawer.
 * Fetches files via platform API client so auth + X-Tenant-Id headers are always enforced,
 * and revokes Blob URLs cleanly on close or unmount.
 */
export default function InvoiceFilePreviewDrawer({open, invoiceId, title, onClose}: InvoiceFilePreviewDrawerProps) {
  const {t} = useI18n();
  const pageSelected = usePageSelected();
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fileState, setFileState] = useState<LoadedFileState | null>(null);

  useEffect(() => {
    if (!open || !pageSelected || !invoiceId) {
      setFileState((prev) => {
        if (prev?.blobUrl) URL.revokeObjectURL(prev.blobUrl);
        return null;
      });
      setError(null);
      setLoading(false);
      return;
    }

    const controller = new AbortController();
    let createdUrl: string | null = null;
    setLoading(true);
    setError(null);

    request<Response>(getInvoiceFileUrl(invoiceId, false), {
      method: 'GET',
      responseType: 'response',
      signal: controller.signal,
      notifyOnError: false,
    })
      .then(async (response) => {
        const contentType = (response.headers.get('content-type') || 'application/octet-stream')
          .split(';')[0]
          .trim()
          .toLowerCase();
        const fileName = parseFileNameFromDisposition(
          response.headers.get('content-disposition'),
          title || `${invoiceId}`,
        );
        const blob = await response.blob();
        if (controller.signal.aborted) return;
        const typedBlob = new Blob([blob], {type: contentType});
        createdUrl = URL.createObjectURL(typedBlob);
        let textPreview: string | null = null;
        if ((contentType === 'application/xml' || contentType === 'text/xml') && blob.size <= 512 * 1024) {
          textPreview = await blob.text();
        }
        if (controller.signal.aborted) {
          URL.revokeObjectURL(createdUrl);
          return;
        }
        setFileState({
          fileName,
          contentType,
          blobUrl: createdUrl,
          textPreview,
          fileSize: blob.size,
        });
      })
      .catch((cause) => {
        if (controller.signal.aborted) return;
        if (isHttpError(cause) && cause.status === 404) {
          setError(t('invoice.preview.noFile', '该发票暂无可预览的原件文件（可能为手工录入或历史数据）'));
        } else {
          setError(resolveApiErrorMessage(cause, t('invoice.preview.loadFailed', '加载发票原件失败')));
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });

    return () => {
      controller.abort();
      if (createdUrl) {
        URL.revokeObjectURL(createdUrl);
      }
    };
  }, [open, pageSelected, invoiceId, title, t]);

  const handleDownload = () => {
    if (!fileState) return;
    const anchor = document.createElement('a');
    anchor.href = fileState.blobUrl;
    anchor.download = fileState.fileName;
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
  };

  const isPdf = fileState?.contentType === 'application/pdf';
  const isImage = Boolean(fileState?.contentType.startsWith('image/'));

  return (
    <ResourceDrawer
      open={open && pageSelected}
      placement="right"
      defaultWidth={860}
      title={
        title
          ? t('invoice.preview.titleWithName', '发票原件预览 · {name}', {name: title})
          : t('invoice.preview.title', '发票原件预览')
      }
      footer={
        fileState ? (
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'downloadOriginal',
                sort: 0,
                type: 'primary',
                icon: 'DownloadOutlined',
                text: t('invoice.preview.download', '下载原件'),
                onClick: handleDownload,
              },
            ]}
          />
        ) : undefined
      }
      onClose={onClose}
    >
      <Spin spinning={loading}>
        {error ? <Alert type="warning" showIcon title={error} /> : null}
        {!loading && !error && !fileState ? (
          <Empty description={t('invoice.preview.noFile', '该发票暂无可预览的原件文件（可能为手工录入或历史数据）')} />
        ) : null}
        {fileState ? (
          <Space orientation="vertical" size={12} style={{width: '100%'}}>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {fileState.fileName} · {fileState.contentType} · {(fileState.fileSize / 1024).toFixed(1)} KB
            </Typography.Text>
            {isPdf ? (
              <iframe
                title={fileState.fileName}
                src={fileState.blobUrl}
                style={{width: '100%', height: '72vh', border: '1px solid #d9d9d9', borderRadius: 6}}
              />
            ) : isImage ? (
              <div style={{textAlign: 'center'}}>
                <Image src={fileState.blobUrl} alt={fileState.fileName} style={{maxWidth: '100%', maxHeight: '72vh'}} />
              </div>
            ) : fileState.textPreview ? (
              <pre
                style={{
                  maxHeight: '70vh',
                  overflow: 'auto',
                  padding: 12,
                  borderRadius: 6,
                  background: '#fafafa',
                  border: '1px solid #f0f0f0',
                  fontSize: 12,
                  whiteSpace: 'pre-wrap',
                  wordBreak: 'break-all',
                }}
              >
                {fileState.textPreview}
              </pre>
            ) : (
              <Alert
                type="info"
                showIcon
                title={t('invoice.preview.nonInlineHint', '当前文件格式（如 OFD 数电票）需下载原件使用专业阅读器打开')}
                description={fileState.fileName}
              />
            )}
          </Space>
        ) : null}
      </Spin>
    </ResourceDrawer>
  );
}
