import api from '@/api';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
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
import {Alert, App, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState, type ComponentProps} from 'react';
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

type ImportFormValues = {
  replaceYear?: boolean;
  importText?: string;
};

const defaultImportFormValues = (): ImportFormValues => ({
  replaceYear: false,
  importText: '',
});

const WorkCalendarDaysConfig = ({
  calendarId,
  readOnly = false,
  onInteractionLockChange,
}: WorkCalendarDaysConfigProps) => {
  const {t} = useI18n();
  const {message} = App.useApp();
  const queryClient = useQueryClient();
  const scope = useQueryScope();
  const [tableLocked, setTableLocked] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const [importFormData, setImportFormData] = useState<ImportFormValues>(defaultImportFormValues);
  const [importing, setImporting] = useState(false);
  const importingRef = useRef(false);
  const importFormRef = useRef<SFormHandle>(null);

  const combinedLocked = tableLocked || importOpen || importing;
  useEffect(() => {
    onInteractionLockChange?.(combinedLocked);
    return () => {
      onInteractionLockChange?.(false);
    };
  }, [combinedLocked, onInteractionLockChange]);

  const closeImportDrawer = useCallback(() => {
    if (importingRef.current) return;
    setImportOpen(false);
    setImportFormData(defaultImportFormValues());
  }, []);

  const importFormSchema = useMemo<ComponentProps<typeof SForm>['schema']>(
    () => ({
      type: 'object',
      required: ['importText'],
      properties: {
        replaceYear: {
          type: 'boolean',
          title: t('workCalendars.import.replaceYear', '覆盖所含年份的原有日期配置'),
          default: false,
        },
        importText: {
          type: 'string',
          title: t('workCalendars.button.importDays', '批量导入'),
          pattern: '\\S',
        },
      },
    }),
    [t],
  );

  const importFormUiSchema = useMemo(
    () => ({
      importText: {
        'ui:widget': 'textarea',
        'ui:options': {rows: 10},
        'ui:placeholder': t(
          'workCalendars.import.placeholder',
          '支持 CSV（calendarDate,dayType,name,remark）或 JSON 数组；可点击上方按钮填入示例模板',
        ),
      },
    }),
    [t],
  );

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
        if (readOnly || tableLocked || importingRef.current) return;
        setImportFormData(defaultImportFormValues());
        setImportOpen(true);
      },
    }),
    [readOnly, tableLocked],
  );

  const handleImportSubmit = useCallback(async (values: ImportFormValues) => {
    if (importingRef.current) return;
    let parsed: ReturnType<typeof parseWorkCalendarImportText>;
    try {
      parsed = parseWorkCalendarImportText(values.importText ?? '');
    } catch {
      message.error(
        t(
          'workCalendars.import.invalidFormat',
          '请输入合法的 CSV（calendarDate,dayType,name,remark）或 JSON 数组，每条需包含日期、类型（HOLIDAY/WORKDAY）与名称',
        ),
      );
      return;
    }
    importingRef.current = true;
    setImporting(true);
    try {
      await post(`${calendarConfig.baseUrl}/${encodeURIComponent(calendarId)}/days/import`, {
        items: parsed,
        replaceYear: Boolean(values.replaceYear),
      });
      message.success(t('workCalendars.import.success', '批量导入成功'));
      setImportOpen(false);
      setImportFormData(defaultImportFormValues());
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
      importingRef.current = false;
      setImporting(false);
    }
  }, [calendarId, message, queryClient, scope, t]);

  if (!calendarId) {
    return <div style={{flex: 1, minHeight: 0}} />;
  }

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      {readOnly && (
        <Alert
          type="info"
          showIcon
          style={{flexShrink: 0}}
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
          allowTabEviction={!importOpen && !importing}
          onInteractionLockChange={setTableLocked}
          loadPage={loadPage}
          initialValues={{calendarId, dayType: 'HOLIDAY'}}
          formUiSchema={formUiSchema}
          formSchemaTransform={formSchemaTransform}
          columnOverrides={columnOverrides}
          customButtonEvents={customButtonEvents}
          rowSelection={{isRowSelectable: () => !importOpen && !importing}}
          isButtonDisabled={(button) =>
            importOpen
            || importing
            || (readOnly && ['add', 'edit', 'delete', 'import.days'].includes(button.key ?? ''))
          }
          beforeSubmit={({action, formData, currentEditing}) =>
            workCalendarDaySubmission(calendarId, action, formData, currentEditing)
          }
        />
      </div>
      <ResourceDrawer
        rootClassName="work-calendar-import-drawer"
        placement="right"
        defaultWidth={640}
        minWidth={380}
        open={importOpen}
        locked={importing}
        title={t('workCalendars.import.title', '批量导入节假日与调休安排')}
        onClose={closeImportDrawer}
        footer={(
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 0,
                text: t('cancel', '取消'),
                disabled: importing,
                onClick: closeImportDrawer,
              },
              {
                key: 'import',
                sort: 1,
                type: 'primary',
                text: t('ok', '确定'),
                loading: importing,
                disabled: importing,
                onClick: () => importFormRef.current?.submit(),
              },
            ]}
          />
        )}
      >
        {importOpen && (
          <div style={{display: 'flex', flexDirection: 'column', gap: 12}}>
            <div style={{display: 'flex', justifyContent: 'flex-end'}}>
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
                  fillCsv: () => setImportFormData((current) => ({...current, importText: WORK_CALENDAR_IMPORT_CSV_TEMPLATE})),
                  fillJson: () => setImportFormData((current) => ({...current, importText: WORK_CALENDAR_IMPORT_JSON_TEMPLATE})),
                }}
              />
            </div>
            <SForm
              key={calendarId}
              ref={importFormRef}
              hideSubmit
              schema={importFormSchema}
              uiSchema={importFormUiSchema}
              formData={importFormData}
              disabled={importing}
              onChange={(event) => setImportFormData((event.formData ?? defaultImportFormValues()) as ImportFormValues)}
              onSubmit={(event) => void handleImportSubmit((event.formData ?? {}) as ImportFormValues)}
            />
          </div>
        )}
      </ResourceDrawer>
    </div>
  );
};

export default WorkCalendarDaysConfig;
