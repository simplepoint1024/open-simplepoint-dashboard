import {usePageLocation} from '@simplepoint/shared/page/hooks';
import {useMemo} from 'react';
import McpCapabilities from '../McpServers/Capabilities';

export default function McpCapabilitiesPage() {
  const ownerLocation = usePageLocation();
  const initialServerId = useMemo(() => {
    const url = new URL(ownerLocation, 'https://simplepoint.invalid');
    return url.searchParams.get('serverId') || undefined;
  }, [ownerLocation]);

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', overflow: 'hidden'}}>
      <McpCapabilities initialServerId={initialServerId} />
    </div>
  );
}
