import React, {useCallback, useEffect, useRef, useState} from 'react';
import {MAX_TABLE_COLUMN_WIDTH, MIN_TABLE_COLUMN_WIDTH} from './settings';
import {computeResizedWidth} from './resizable';

export type ResizableHeaderCellProps = React.ThHTMLAttributes<HTMLTableCellElement> & {
  resizable?: boolean;
  resizeWidth?: number;
  minWidth?: number;
  maxWidth?: number;
  onResizePreview?: (width: number) => void;
  onResizeCommit?: (width: number) => void;
  onResizeReset?: () => void;
};

/**
 * Shared pointer-driven resizable table header cell for both Table (SimpleTable) and DataTable.
 *
 * Uses native Pointer Events + actual rendered header width on drag start so dragging works
 * smoothly in both directions without jumping, never clips inside ellipsis headers, never
 * triggers column sorting on release, and only persists preferences once on pointerup.
 */
export const ResizableHeaderCell: React.FC<ResizableHeaderCellProps> = ({
  resizable,
  resizeWidth,
  minWidth = MIN_TABLE_COLUMN_WIDTH,
  maxWidth = MAX_TABLE_COLUMN_WIDTH,
  onResizePreview,
  onResizeCommit,
  onResizeReset,
  className,
  children,
  onClick,
  ...restProps
}) => {
  const thRef = useRef<HTMLTableCellElement>(null);
  const cleanupRef = useRef<(() => void) | null>(null);
  const suppressClickRef = useRef(false);
  const [dragging, setDragging] = useState(false);

  useEffect(() => () => {
    cleanupRef.current?.();
    cleanupRef.current = null;
  }, []);

  const handlePointerDown = useCallback((event: React.PointerEvent<HTMLSpanElement>) => {
    if (!resizable || event.button !== 0) return;
    event.preventDefault();
    event.stopPropagation();

    cleanupRef.current?.();

    const handleEl = event.currentTarget;
    const pointerId = event.pointerId;
    try {
      handleEl.setPointerCapture?.(pointerId);
    } catch {
      // Synthetic pointer events in tests or unsupported environments may not support capture.
    }

    const measuredWidth = thRef.current?.getBoundingClientRect().width ?? 0;
    const startWidth = measuredWidth > 0 ? measuredWidth : (resizeWidth ?? 150);
    const startX = event.clientX;
    let latestWidth = computeResizedWidth(startWidth, 0, minWidth, maxWidth);
    let moved = false;

    const prevCursor = document.body.style.cursor;
    const prevUserSelect = document.body.style.userSelect;
    document.body.style.cursor = 'col-resize';
    document.body.style.userSelect = 'none';
    setDragging(true);

    const onPointerMove = (moveEvent: PointerEvent) => {
      const deltaX = moveEvent.clientX - startX;
      if (Math.abs(deltaX) >= 1) moved = true;
      const nextWidth = computeResizedWidth(startWidth, deltaX, minWidth, maxWidth);
      if (nextWidth !== latestWidth) {
        latestWidth = nextWidth;
        onResizePreview?.(nextWidth);
      }
    };

    const finish = (commit: boolean) => {
      window.removeEventListener('pointermove', onPointerMove);
      window.removeEventListener('pointerup', onPointerUp);
      window.removeEventListener('pointercancel', onPointerCancel);
      try {
        if (handleEl.hasPointerCapture?.(pointerId)) {
          handleEl.releasePointerCapture(pointerId);
        }
      } catch {
        // Ignore release errors if element unmounted.
      }
      document.body.style.cursor = prevCursor;
      document.body.style.userSelect = prevUserSelect;
      cleanupRef.current = null;
      setDragging(false);

      if (moved) {
        suppressClickRef.current = true;
        window.setTimeout(() => {
          suppressClickRef.current = false;
        }, 0);
      }

      if (commit && moved) {
        onResizeCommit?.(latestWidth);
      } else if (!commit && moved) {
        onResizePreview?.(Math.round(startWidth));
      }
    };

    const onPointerUp = () => finish(true);
    const onPointerCancel = () => finish(false);

    cleanupRef.current = () => finish(false);
    window.addEventListener('pointermove', onPointerMove);
    window.addEventListener('pointerup', onPointerUp);
    window.addEventListener('pointercancel', onPointerCancel);
  }, [resizable, resizeWidth, minWidth, maxWidth, onResizePreview, onResizeCommit]);

  const handleCellClick = useCallback((event: React.MouseEvent<HTMLTableCellElement>) => {
    if (suppressClickRef.current) {
      event.preventDefault();
      event.stopPropagation();
      return;
    }
    onClick?.(event);
  }, [onClick]);

  if (!resizable) {
    return (
      <th {...restProps} className={className} onClick={onClick}>
        {children}
      </th>
    );
  }

  return (
    <th
      {...restProps}
      ref={thRef}
      className={[className, 'sp-table-resizable-th', dragging && 'sp-table-resizable-th-dragging'].filter(Boolean).join(' ')}
      onClick={handleCellClick}
    >
      {children}
      <span
        role="separator"
        aria-orientation="vertical"
        className={['sp-table-resize-handle', dragging && 'sp-table-resize-handle-active'].filter(Boolean).join(' ')}
        onPointerDown={handlePointerDown}
        onMouseDown={event => {
          event.stopPropagation();
        }}
        onClick={event => {
          event.preventDefault();
          event.stopPropagation();
        }}
        onDoubleClick={event => {
          event.preventDefault();
          event.stopPropagation();
          onResizeReset?.();
        }}
      />
    </th>
  );
};

export default ResizableHeaderCell;
