import {Typography} from 'antd';
import type {ReactNode} from 'react';

export function FieldRow({label, hint, children}: {label: string; hint?: string; children: ReactNode}) {
  return (
    <div style={{display: 'flex', flexDirection: 'column', gap: 4}}>
      <Typography.Text strong style={{fontSize: 12}}>
        {label}
      </Typography.Text>
      {children}
      {hint ? (
        <Typography.Text type="secondary" style={{fontSize: 11}}>
          {hint}
        </Typography.Text>
      ) : null}
    </div>
  );
}
