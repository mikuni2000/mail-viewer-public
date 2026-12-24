import { useQuery } from '@tanstack/react-query';
import { MailDetail } from '../types/mail';
import { domainInfoQuery } from '../api/queries';

export function useDomainInfo(detail: MailDetail | null, isSentOrDraft: boolean) {
  const dmarcStatus = detail?.authResult?.dmarc?.status?.toLowerCase();
  const isDmarcPass = dmarcStatus === 'pass';
  const targetDomain = (detail?.authResult?.dmarc?.domain || detail?.fromHeader?.domain || '').trim();
  const shouldShowDomainAge = !isSentOrDraft && isDmarcPass && Boolean(targetDomain);

  const { data, isFetching } = useQuery({
    ...domainInfoQuery(targetDomain),
    enabled: shouldShowDomainAge,
  });

  return {
    authDomainInfo: shouldShowDomainAge ? (data ?? null) : null,
    authDomainLoading: shouldShowDomainAge && isFetching,
    shouldShowDomainAge,
    dmarcStatus,
  };
}
