import {asyncComponent} from '../AsyncComponent';
import {Alert, Modal, Spin} from 'antd';
import {Suspense, useEffect, useState} from 'react';
import {useQueryClient} from '@tanstack/react-query';
import {get, post} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import SimpleTable from '../SimpleTable';
import StatusTag, {type StatusTone} from '../StatusTag';
import SnapshotView from './SnapshotView';
import SubmissionDialog from './SubmissionDialog';
import {submissionUrl, type Submission} from './types';
import ExecutionStepHistory from './ExecutionStepHistory';

const Progress = asyncComponent(() => import('../WorkflowRuntime/ProgressDrawer'));
const executionTones: Record<string, StatusTone> = {
  PENDING: 'neutral', WAITING: 'neutral', PROCESSING: 'processing', WAITING_RESULT: 'processing',
  SUCCEEDED: 'success', REJECTED: 'error', ATTENTION: 'warning', CANCELLED: 'neutral', SKIPPED: 'neutral',
};
type Row = {id: string; processInstanceId?: string; canSnapshot: boolean; canProgress: boolean; canRetry: boolean; canResubmit: boolean; canExecutionSteps: boolean};

/** Standard server-schema table; recovery always resumes the existing accepted intent. */
export default function SubmissionHistory({applicationId, pageId, recordId, onInteractionLockChange}: {
  applicationId: string; pageId: string; recordId?: string; onInteractionLockChange?: (locked: boolean) => void;
}) {
  const {t} = useI18n(), selected = usePageSelected(), operation = useOperationScope(`${applicationId}:${pageId}:${recordId ?? ''}`);
  const queries = useQueryClient(), scope = useQueryScope();
  const [snapshot, setSnapshot] = useState<string>(), [progress, setProgress] = useState<string>();
  const [execution, setExecution] = useState<string>();
  const [resubmit, setResubmit] = useState<Submission>();
  const [error, setError] = useState('');
  const [tableLocked, setTableLocked] = useState(false);
  useEffect(() => {onInteractionLockChange?.(tableLocked || operation.busy || !!snapshot || !!progress || !!resubmit || !!execution);},
    [tableLocked, operation.busy, snapshot, progress, resubmit, execution, onInteractionLockChange]);
  const url = submissionUrl(applicationId, pageId);
  const historyUrl = recordId ? url.replace(/\/submissions$/, `/records/${encodeURIComponent(recordId)}/submissions`) : url;
  const name = `app.submissions.${pageId}`;
  const refresh = () => void queries.invalidateQueries({queryKey: scopedQueryKey(scope, [historyUrl, name])});
  const reason = (value?: string) => value ? t(`app.submission.status.${value}`, t(`app.error.${value}`, value)) : null;
  const act = async (id: string, action: "resubmit" | "retry") => {
    const request = operation.begin(); if (!request) return;
    setError('');
    try {
      const endpoint = `${url}/${encodeURIComponent(id)}`;
      const options = {signal: request.signal, notifyOnError: false};
      if (action === 'resubmit') {
        const result = await get<Submission>(endpoint, undefined, options);
        if (operation.current(request.signal)) setResubmit(result);
      } else {
        await post(`${endpoint}/${action}`, {}, options);
        if (operation.current(request.signal)) refresh();
      }
    } catch (cause) {
      if (operation.current(request.signal)) setError(resolveApiErrorMessage(cause, t('app.submission.failed', '提交未完成')));
    } finally {operation.finish(request);}
  };
  return <div style={{display: 'flex', flexDirection: 'column', flex: 1, minHeight: 0, minWidth: 0}}>
    {error && <Alert showIcon type="error" title={error}/>}
    <SimpleTable<Row> name={name} baseUrl={historyUrl} rowActions i18nNamespaces={['app-workbench', 'workflow']}
      onInteractionLockChange={setTableLocked}
      columnOverrides={{externalStatus: {render: value => value ? <StatusTag label={t(value === 'WAITING_RESULT'
          ? 'app.submission.externalWaiting' : `app.submission.status.${value}`, value)}
          tone={executionTones[value] ?? 'neutral'}/> : null},
        externalReason: {render: reason},
        id: {hidden: true}, definitionId: {hidden: true}, processInstanceId: {hidden: true},
        canSnapshot: {hidden: true}, canProgress: {hidden: true}, canRetry: {hidden: true}, canResubmit: {hidden: true},
        canExecutionSteps: {hidden: true}}}
      isButtonDisabled={(button, _keys, rows) => operation.busy || !!snapshot || !!progress || !!resubmit || !!execution || rows.length !== 1
        || button.key === 'snapshot' && !rows[0].canSnapshot || button.key === 'progress' && !rows[0].canProgress
        || button.key === 'executionSteps' && !rows[0].canExecutionSteps
        || button.key === 'retry' && !rows[0].canRetry || button.key === 'resubmit' && !rows[0].canResubmit}
      customButtonEvents={{snapshot: (_keys, rows) => setSnapshot(rows[0].id), progress: (_keys, rows) => setProgress(rows[0].processInstanceId),
        executionSteps: (_keys, rows) => setExecution(rows[0].id),
        retry: (_keys, rows) => void act(rows[0].id, 'retry'), resubmit: (_keys, rows) => void act(rows[0].id, 'resubmit')}}/>
    <Modal open={!!snapshot && selected} width="min(1050px, 94vw)" footer={null} destroyOnHidden
      title={t('app.submission.snapshot', '业务快照')} onCancel={() => setSnapshot(undefined)}>
      {snapshot && <SnapshotView url={`${historyUrl}/${encodeURIComponent(snapshot)}/snapshot`}/>}
    </Modal>
    {progress && <Suspense fallback={<Spin/>}><Progress id={progress} onClose={() => setProgress(undefined)}/></Suspense>}
    {execution && <ExecutionStepHistory key={execution} endpoint={`${historyUrl}/${encodeURIComponent(execution)}/execution-steps`}
      retryEndpoint={`${url}/${encodeURIComponent(execution)}/execution-steps`} onClose={() => setExecution(undefined)}/>}
    {resubmit && <SubmissionDialog applicationId={applicationId} pageId={pageId} previousSubmissionId={resubmit.id}
      definition={{id: resubmit.definitionId, version: resubmit.definitionVersion}}
      onAccepted={refresh} onClose={() => setResubmit(undefined)}/>}
  </div>;
}
