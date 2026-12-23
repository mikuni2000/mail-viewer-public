'use client';

import { useState, useEffect } from 'react';
import { DomainInfo, MailDetail, domainInfoCache } from '../types/mail';
import { trackedFetch } from '../utils/networkActivity';

export function useDomainInfo(detail: MailDetail | null, isSentOrDraft: boolean) {
  const [authDomainInfo, setAuthDomainInfo] = useState<DomainInfo | null>(null);
  const [authDomainLoading, setAuthDomainLoading] = useState<boolean>(false);

  const dmarcStatus = detail?.authResult?.dmarc?.status?.toLowerCase();
  const isDmarcPass = dmarcStatus === 'pass';
  const targetDomain = (detail?.authResult?.dmarc?.domain || detail?.fromHeader?.domain || '').trim();
  const shouldShowDomainAge = !isSentOrDraft && isDmarcPass && Boolean(targetDomain);

  useEffect(() => {
    if (!shouldShowDomainAge || !targetDomain) {
      setAuthDomainInfo(null);
      setAuthDomainLoading(false);
      return;
    }

    if (domainInfoCache.has(targetDomain)) {
      setAuthDomainInfo(domainInfoCache.get(targetDomain)!);
      setAuthDomainLoading(false);
      return;
    }

    let isMounted = true;
    setAuthDomainLoading(true);
    trackedFetch(`/api/domain-info?domain=${encodeURIComponent(targetDomain)}`)
      .then((res) => {
        if (!res.ok) throw new Error('HTTP ' + res.status);
        return res.json();
      })
      .then((data: DomainInfo) => {
        if (isMounted) {
          domainInfoCache.set(targetDomain, data);
          setAuthDomainInfo(data);
          setAuthDomainLoading(false);
        }
      })
      .catch(() => {
        if (isMounted) {
          setAuthDomainLoading(false);
        }
      });

    return () => {
      isMounted = false;
    };
  }, [shouldShowDomainAge, targetDomain]);

  return {
    authDomainInfo,
    authDomainLoading,
    shouldShowDomainAge,
    dmarcStatus,
  };
}

