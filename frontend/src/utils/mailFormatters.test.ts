import { describe, expect, it } from 'vitest';
import type { DomainAuth } from '../types/mail';
import { resolveLinkAuthStatus } from './mailFormatters';

const auth = (dmarcStatus: string | null): DomainAuth => ({
  authenticated: true,
  overallStatus: 'PASS',
  dmarc: dmarcStatus ? { status: dmarcStatus, domain: 'example.com' } : null,
});

describe('resolveLinkAuthStatus', () => {
  it('treats a missing DMARC result as unverified even when the overall status is PASS', () => {
    expect(resolveLinkAuthStatus(auth(null))).toBe('NONE');
    expect(resolveLinkAuthStatus(null)).toBe('NONE');
  });

  it('uses the DMARC status when present', () => {
    expect(resolveLinkAuthStatus(auth('pass'))).toBe('PASS');
    expect(resolveLinkAuthStatus(auth('fail'))).toBe('FAIL');
  });
});
