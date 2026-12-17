import {useData} from '@simplepoint/shared/api/methods';
import {fetchInvoiceCapabilities, type InvoiceCapabilitiesView} from '@/api/invoice';

export const DEFAULT_INVOICE_CAPABILITIES: InvoiceCapabilitiesView = {
  canUploadWallet: false,
  canEditWallet: false,
  canShareWallet: false,
  canVerify: false,
  canViewPool: false,
  canManagePool: false,
  canViewRisks: false,
  canManageRisks: false,
  canViewEntities: false,
  canManageEntities: false,
  canViewProviders: false,
  canManageProviders: false,
  canManagePlatformProviders: false,
  canManageSettings: false,
  scopeType: '',
};

/**
 * Fetches server-derived invoice module capabilities scoped to the active query scope
 * (tenant / role / context) and active page lifecycle.
 */
export function useInvoiceCapabilities(enabled = true) {
  const query = useData<InvoiceCapabilitiesView>(
    ['common', 'invoice', 'capabilities'],
    ({signal}) => fetchInvoiceCapabilities(signal),
    {
      enabled,
      staleTime: 30_000,
      retry: false,
    },
  );

  return {
    capabilities: query.data ?? DEFAULT_INVOICE_CAPABILITIES,
    loaded: Boolean(query.data),
    loading: query.isPending,
    error: query.error,
    refetch: query.refetch,
  };
}
