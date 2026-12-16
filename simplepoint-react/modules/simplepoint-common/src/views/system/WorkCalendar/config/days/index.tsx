import api from '@/api';
import SimpleTable from '@simplepoint/components/SimpleTable';
import type {SimpleTablePageRequest} from '@simplepoint/components/SimpleTable/types';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {normalizePage, type RawPage} from '@simplepoint/shared/types/request';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Input, Modal, Space, Switch, Tag, Typography} from 'antd';
import {useCallback, useMemo, useState} from 'react';
import {
  WORK_CALENDAR_IMPORT_CSV_TEMPLATE,
  WORK_CALENDAR_IMPORT_JSON_TEMPLATE,
  parseWorkCalendarImportText,
  workCalendarDayFormSchema,
  workCalendarDaySubmission,
} from './model';

const baseConfig = api['system.work-calendar-days'];
const calendarConfig = api['system.work-calendars'];

export interface WorkCalendarDaysConfigProps {
  calendarId: string;
  readOnly?: boolean;
  onInteractionLockChange?: (locked: boolean) => void;
}

type DayRow = {
  id: string;
  calendarId?: string;
  calendarDate?: string;
  dayType?: 'HOLIDAY' | 'WORKDAY' | string;
  name?: string;
  remark?: string;
};

const WorkCalendarDaysConfig = ({
  calendarId,
  readOnly = false,
  onInteractionLockChange,
}: WorkCalendarDaysConfigProps) => {
  const {t} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const scope = useQueryScope();
  const [importOpen, setImportOpen] = useState(false);
  const [importText, setImportText] = useState('');
  const [replaceYear, setReplaceYear] = useState(false);
  const [importing, setImporting] = useState(false);

  const loadPage = useCallback(
    async ({page, size, filters, sort, signal}: SimpleTablePageRequest) =>
      normalizePage(
        await get<RawPage<DayRow>>(
          baseConfig.baseUrl,
          {
            ...filters,
            parentCalendarId: calendarId,
            page,
            size,
            ...(sort ? {sort} : {}),
          },
          {signal},
        ),
      ),
    [calendarId],
  );

  const formUiSchema = useMemo(
    () => ({
      calendarId: {
        'ui:widget': 'hidden',
      },
    }),
    [],
  );

  const formSchemaTransform = useCallback(
    (schema: TableSchema) =>
      workCalendarDayFormSchema(schema, {
        holiday: t('workCalendars.dayType.HOLIDAY', '法定放假'),
        workday: t('workCalendars.dayType.WORKDAY', '调休补班'),
      }),
    [t],
  );

  const columnOverrides = useMemo(
    () => ({
      dayType: {
        render: (value: unknown) => {
          if (value === 'HOLIDAY') {
            return (
              <Tag color="red">
                {t('workCalendars.dayType.HOLIDAY', '法定放假')}
              </Tag>
            );
          }
          if (value === 'WORKDAY') {
            return (
              <Tag color="blue">
                {t('workCalendars.dayType.WORKDAY', '调休补班')}
              </Tag>
            );
          }
          return String(value ?? '');
        },
      },
    }),
    [t],
  );

  const customButtonEvents = useMemo(
    () => ({
      'import.days': () => {
        if (readOnly) return;
        setImportOpen(true);
      },
    }),
    [readOnly],
  );

  const handleImportOk = useCallback(async () => {
    let parsed: ReturnType<typeof parseWorkCalendarImportText>;
    try {
      parsed = parseWorkCalendarImportText(importText);
    } catch {
      message.error(
        t(
          'workCalendars.import.invalidFormat',
          '请输入合法的 CSV（calendarDate,dayType,name,remark）或 JSON 数组，每条需包含日期、类型（HOLIDAY/WORKDAY）与名称',
        ),
      );
      return;
    }
    setImporting(true);
    try {
      await post(`${calendarConfig.baseUrl}/${encodeURIComponent(calendarId)}/days/import`, {
        items: parsed,
        replaceYear,
      });
      message.success(t('workCalendars.import.success', '批量导入成功'));
      setImportOpen(false);
      setImportText('');
      await queryClient.invalidateQueries({
        queryKey: scopedQueryKey(scope, [baseConfig.baseUrl, baseConfig.name]),
      });
    } catch (error) {
      message.error(
        resolveApiErrorMessage(
          error,
          t('workCalendars.import.failed', '批量导入失败，请检查数据格式后重试。'),
        ),
      );
    } finally {
      setImporting(false);
    }
  }, [calendarId, importText, message, queryClient, replaceYear, scope, t]);

  if (!calendarId) {
    return <div style={{flex: 1, minHeight: 0}} />;
  }

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      {readOnly && (
        <Alert
          type="info"
          showIcon
          title={t(
            'workCalendars.notice.readonlyTemplate',
            '当前查看的是平台共享工作日历模板，组织内只读；如需追加企业自定义假期，请点击「复制到本组织」。',
          )}
        />
      )}
      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
        <SimpleTable<DayRow>
          {...baseConfig}
          key={calendarId}
          queryContext={calendarId}
          confirmDiscard
          onInteractionLockChange={onInteractionLockChange}
          loadPage={loadPage}
          initialValues={{calendarId, dayType: 'HOLIDAY'}}
          formUiSchema={formUiSchema}
          formSchemaTransform={formSchemaTransform}
          columnOverrides={columnOverrides}
          customButtonEvents={customButtonEvents}
          isButtonDisabled={(button) =>
            readOnly && ['add', 'edit', 'delete', 'import.days'].includes(button.key ?? '')
          }
          beforeSubmit={({action, formData, currentEditing}) =>
            workCalendarDaySubmission(calendarId, action, formData, currentEditing)
          }
        />
      </div>
      <Modal
        open={importOpen}
        title={t('workCalendars.import.title', '批量导入节假日与调休安排')}
        confirmLoading={importing}
        onOk={() => void handleImportOk()}
        onCancel={() => {
          if (!importing) setImportOpen(false);
        }}
        destroyOnHidden
        width={640}
      >
        <Space orientation="vertical" size={12} style={{width: '100%'}}>
          <Space align="center" style={{width: '100%', justifyContent: 'space-between'}} wrap>
            <Space align="center">
              <Switch checked={replaceYear} onChange={setReplaceYear} />
              <Typography.Text>
                {t('workCalendars.import.replaceYear', '覆盖所含年份的原有日期配置')}
              </Typography.Text>
            </Space>
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              isButtonDisabled={() => importing}
              buttons={[
                {
                  key: 'fillCsv',
                  sort: 1,
                  text: t('workCalendars.import.fillCsvTemplate', '填入 CSV 示例'),
                },
                {
                  key: 'fillJson',
                  sort: 2,
                  text: t('workCalendars.import.fillJsonTemplate', '填入 JSON 示例'),
                },
              ]}
              onButtonEvents={{
                fillCsv: () => setImportText(WORK_CALENDAR_IMPORT_CSV_TEMPLATE),
                fillJson: () => setImportText(WORK_CALENDAR_IMPORT_JSON_TEMPLATE),
              }}
            />
          </Space>
          <Input.TextArea
            rows={10}
            value={importText}
            onChange={(event) => setImportText(event.target.value)}
            placeholder={t(
              'workCalendars.import.placeholder',
              '支持 CSV（calendarDate,dayType,name,remark）或 JSON 数组；可点击上方按钮填入示例模板',
            )}
          />
        </Space>
      </Modal>
    </div>
  );
};

export default WorkCalendarDaysConfig;
