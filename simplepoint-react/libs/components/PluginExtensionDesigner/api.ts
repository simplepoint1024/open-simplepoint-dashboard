import {request} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import {
  toRegisterLowCodePublishPayload,
  type DesignerScope,
  type DownloadedPackageResult,
  type LowCodeManifestPreviewResponse,
  type LowCodePackageBuildRequest,
} from './types';

function lowCodeBaseUrl(scope: DesignerScope): string {
  return `/common/plugins/${scope}/lowcode`;
}

/** Extracts download filename from Content-Disposition header (RFC 5987 & quoted/unquoted). */
export function extractPackageFilename(
  contentDisposition: string | null | undefined,
  fallbackFilename: string,
): string {
  if (!contentDisposition) {
    return fallbackFilename;
  }
  const utf8Match = /filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;\s]+)/i.exec(contentDisposition);
  if (utf8Match?.[1]) {
    try {
      const decoded = decodeURIComponent(utf8Match[1].replace(/^["']|["']$/g, ''));
      const sanitized = decoded.replace(/[\\/]/g, '_').trim();
      if (sanitized) return sanitized;
    } catch {
      // Fall through to standard filename parameter.
    }
  }
  const quotedMatch = /filename\s*=\s*"([^"]+)"/i.exec(contentDisposition);
  if (quotedMatch?.[1]) {
    const sanitized = quotedMatch[1].replace(/[\\/]/g, '_').trim();
    if (sanitized) return sanitized;
  }
  const bareMatch = /filename\s*=\s*([^;\s]+)/i.exec(contentDisposition);
  if (bareMatch?.[1]) {
    const sanitized = bareMatch[1]
      .replace(/^["']|["']$/g, '')
      .replace(/[\\/]/g, '_')
      .trim();
    if (sanitized) return sanitized;
  }
  return fallbackFilename;
}

function triggerBrowserDownload(blob: Blob, filename: string): void {
  if (typeof document === 'undefined' || typeof URL === 'undefined' || !URL.createObjectURL) {
    return;
  }
  const objectUrl = URL.createObjectURL(blob);
  try {
    const anchor = document.createElement('a');
    anchor.href = objectUrl;
    anchor.download = filename;
    anchor.style.display = 'none';
    document.body.appendChild(anchor);
    anchor.click();
    document.body.removeChild(anchor);
  } finally {
    if (typeof URL.revokeObjectURL === 'function') {
      URL.revokeObjectURL(objectUrl);
    }
  }
}

/** Calls POST /common/plugins/{scope}/lowcode/preview-manifest for live server validation & canonical manifest preview. */
export function previewLowCodePackage(
  scope: DesignerScope,
  payload: LowCodePackageBuildRequest,
  signal?: AbortSignal,
): Promise<LowCodeManifestPreviewResponse> {
  return post<LowCodeManifestPreviewResponse>(`${lowCodeBaseUrl(scope)}/preview-manifest`, payload, {
    signal,
    notifyOnError: false,
  });
}

/**
 * Calls POST /common/plugins/{scope}/lowcode/package via the platform HTTP client (automatically
 * attaching CSRF, credentials, X-Tenant-Id, X-Role-Id, and X-Context-Id headers), triggers browser
 * file download of the verified `.sppkg` archive, and returns package metadata.
 */
export async function downloadLowCodePackage(
  scope: DesignerScope,
  payload: LowCodePackageBuildRequest,
  signal?: AbortSignal,
): Promise<DownloadedPackageResult> {
  const response = await request<Response>(`${lowCodeBaseUrl(scope)}/package`, {
    method: 'POST',
    json: payload,
    responseType: 'response',
    headers: {
      Accept: 'application/zip, application/octet-stream, application/json',
    },
    signal,
    notifyOnError: false,
  });

  const fallbackFilename = `${payload.pluginId.trim() || 'lowcode-pack'}-${payload.version.trim() || '1.0.0'}.sppkg`;
  const filename = extractPackageFilename(response.headers.get('content-disposition'), fallbackFilename);
  const sha256 = response.headers.get('x-plugin-package-sha256') ?? response.headers.get('x-sppkg-sha256') ?? null;
  const blob = await response.blob();
  triggerBrowserDownload(blob, filename);

  return {
    filename,
    sha256,
    sizeBytes: blob.size,
  };
}

/**
 * Calls POST /common/plugins/{scope}/lowcode using the exact backend
 * {@code RegisterLowCodeExtensionRequest} wire contract.
 */
export function publishLowCodePackage(
  scope: DesignerScope,
  payload: LowCodePackageBuildRequest,
  signal?: AbortSignal,
): Promise<{pluginId: string; name: string}> {
  const registerPayload = toRegisterLowCodePublishPayload(payload);
  return post<{pluginId: string; name: string}>(lowCodeBaseUrl(scope), registerPayload, {
    signal,
    notifyOnError: false,
  });
}

/** Dispatches the platform-wide plugin lifecycle refresh CustomEvent. */
export function dispatchPluginsChangedEvent(reason: string, pluginId?: string): void {
  if (typeof window === 'undefined') return;
  window.dispatchEvent(
    new CustomEvent('sp:plugins-changed', {
      detail: {reason, pluginId},
    }),
  );
}
