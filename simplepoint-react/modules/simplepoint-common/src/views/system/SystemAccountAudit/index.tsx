import api from '@/api/index';
import SimpleTable from '@simplepoint/components/SimpleTable';

const baseConfig = api['system.account-audit'];

export default function SystemAccountAudit() {
  return <SimpleTable {...baseConfig}/>;
}
