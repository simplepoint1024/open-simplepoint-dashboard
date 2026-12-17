import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {Input, Space} from 'antd';
import {type ReactNode, useMemo} from 'react';
import {currentYearMonth, shiftYearMonth} from './status';

type Props = {
  month: string;
  disabled?: boolean;
  onChange: (nextMonth: string) => void;
  extra?: ReactNode;
};

export default function MonthPeriodBar({month, disabled = false, onChange, extra}: Props) {
  const navButtons = useMemo<TableButtonProps[]>(
    () => [
      {key: 'prev-month', sort: 0, text: '上月', icon: 'LeftOutlined', disabled},
      {key: 'curr-month', sort: 1, text: '本月', disabled},
      {key: 'next-month', sort: 2, text: '下月', icon: 'RightOutlined', disabled},
    ],
    [disabled],
  );

  const navEvents = useMemo(
    () => ({
      'prev-month': () => onChange(shiftYearMonth(month, -1)),
      'curr-month': () => onChange(currentYearMonth()),
      'next-month': () => onChange(shiftYearMonth(month, 1)),
    }),
    [month, onChange],
  );

  return (
    <Space size={8} wrap align="center">
      <Input
        type="month"
        value={month}
        disabled={disabled}
        onChange={event => {
          if (event.target.value) {
            onChange(event.target.value);
          }
        }}
        style={{width: 148}}
      />
      <TableActions
        appearance="toolbar"
        selectedKeys={[]}
        selectedRows={[]}
        buttons={navButtons}
        onButtonEvents={navEvents}
      />
      {extra}
    </Space>
  );
}
