import { MailDetail, isSpamFolder, formatFileSize } from '../types/mail';

function escapeHtml(str: string): string {
  return str
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

/**
 * 印刷用タブでは移動先の確認モーダルを出せないため、リンクを見た目だけ残して無効にする。
 * template 内の要素は不活性なので、変換中に外部画像などは読み込まれない。
 */
function disableLinks(bodyHtml: string): string {
  const template = document.createElement('template');
  template.innerHTML = bodyHtml;
  template.content.querySelectorAll('a, area').forEach((el) => {
    el.removeAttribute('href');
    el.removeAttribute('xlink:href');
  });
  return template.innerHTML;
}

export interface OpenMailPrintTabOptions {
  format: 'html' | 'text';
  isSentOrDraft: boolean;
}

/**
 * メール詳細を印刷用の別タブで開き、印刷ダイアログを呼び出します。
 */
export function openMailPrintTab(
  detail: MailDetail,
  { format, isSentOrDraft }: OpenMailPrintTabOptions
): void {
  // ポップアップブロック回避のためクリックハンドラ内で同期的に開く
  const printWindow = window.open('', '_blank');
  if (!printWindow) {
    window.alert('ポップアップがブロックされました。印刷用タブを開くにはポップアップを許可してください。');
    return;
  }
  // 印刷用タブから元のメール画面を操作できないようにする
  printWindow.opener = null;

  const isSpam = detail.isSpam ?? (detail.role === 'JUNK' || isSpamFolder(detail.folder, detail.role));
  const isDmarcPass = detail.authResult?.dmarc?.status?.toLowerCase() === 'pass';
  const blockExternalImages = isSpam || (!isSentOrDraft && !isDmarcPass);

  const cspDirective = blockExternalImages
    ? "default-src 'none'; script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none'; media-src 'none'; img-src data: cid:; style-src 'unsafe-inline'; font-src data:;"
    : "script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none';";

  const imageBlockStyle = blockExternalImages
    ? 'img:not([src^="data:" i]):not([src^="cid:" i]), picture, svg image, video, audio, figure { display: none !important; }'
    : '';

  const subject = escapeHtml(detail.subject || '(題名なし)');
  const from = escapeHtml(detail.from || '');
  const to = escapeHtml(detail.to || '');
  const cc = detail.cc ? escapeHtml(detail.cc) : '';
  const dateText = escapeHtml(detail.sentDate || detail.internalDate || '');

  const attachmentsList =
    detail.attachments && detail.attachments.length > 0
      ? detail.attachments
          .map((att) => {
            const size = att.size != null ? ` (${formatFileSize(att.size)})` : '';
            return escapeHtml(`${att.fileName}${size}`);
          })
          .join(', ')
      : '';

  const bodyContent =
    format === 'html' && detail.htmlBody
      ? `<div class="mail-html-body">${disableLinks(detail.htmlBody)}</div>`
      : `<pre class="mail-text-body">${escapeHtml(detail.textBody || '')}</pre>`;

  const html = `<!DOCTYPE html>
<html lang="ja">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta http-equiv="Content-Security-Policy" content="${cspDirective}">
  <title>${subject}</title>
  <style>
    @page {
      margin: 15mm;
    }
    html, body {
      margin: 0;
      padding: 0;
      background-color: #ffffff;
      color: #111827;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, "Hiragino Kaku Gothic ProN", "Hiragino Sans", Meiryo, sans-serif;
      font-size: 13px;
      line-height: 1.5;
    }
    .print-container {
      max-width: 900px;
      margin: 0 auto;
      padding: 20px 24px;
    }
    .print-header {
      border-bottom: 2px solid #d1d5db;
      padding-bottom: 12px;
      margin-bottom: 16px;
    }
    .print-subject {
      margin: 0 0 10px 0;
      font-size: 18px;
      font-weight: 700;
      color: #111827;
      word-break: break-word;
    }
    .print-meta {
      width: 100%;
      border-collapse: collapse;
      font-size: 12px;
      color: #374151;
    }
    .print-meta th {
      text-align: left;
      vertical-align: top;
      width: 72px;
      padding: 2px 8px 2px 0;
      color: #6b7280;
      font-weight: 600;
      white-space: nowrap;
    }
    .print-meta td {
      padding: 2px 0;
      word-break: break-word;
    }
    .mail-text-body {
      margin: 0;
      white-space: pre-wrap;
      word-break: break-word;
      font-family: inherit;
      font-size: 13px;
      line-height: 1.6;
    }
    .mail-html-body {
      overflow-wrap: anywhere;
    }
    .mail-html-body a {
      color: #2563eb;
      text-decoration: underline;
    }
    .mail-html-body img {
      max-width: 100%;
      height: auto;
    }
    ${imageBlockStyle}
  </style>
</head>
<body>
  <div class="print-container">
    <div class="print-header">
      <h1 class="print-subject">${subject}</h1>
      <table class="print-meta">
        ${from ? `<tr><th>差出人:</th><td>${from}</td></tr>` : ''}
        ${to ? `<tr><th>宛先:</th><td>${to}</td></tr>` : ''}
        ${cc ? `<tr><th>CC:</th><td>${cc}</td></tr>` : ''}
        ${dateText ? `<tr><th>日時:</th><td>${dateText}</td></tr>` : ''}
        ${attachmentsList ? `<tr><th>添付:</th><td>${attachmentsList}</td></tr>` : ''}
      </table>
    </div>
    <div class="print-body">
      ${bodyContent}
    </div>
  </div>
</body>
</html>`;

  let printed = false;
  const triggerPrint = () => {
    if (printed) return;
    printed = true;
    try {
      printWindow.focus();
      printWindow.print();
    } catch {
      // ignore
    }
  };

  printWindow.onload = triggerPrint;
  printWindow.document.open();
  printWindow.document.write(html);
  printWindow.document.close();

  // onload が発火しない環境向けのフォールバック
  window.setTimeout(triggerPrint, 250);
}
