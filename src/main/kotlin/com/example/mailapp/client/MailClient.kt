package com.example.mailapp.client

/**
 * プロトコル非依存（IMAP, Gmail API, Graph API 等）のメール操作クライアント合成ファサード。
 * 各利用元は原則として必要な細粒度インターフェース（[MailConnectionClient], [MailFolderClient],
 * [MailMessageQueryClient], [MailMessageDetailClient], [MailMessageCommandClient]）のみを注入する。
 */
interface MailClient :
    MailConnectionClient,
    MailFolderClient,
    MailMessageQueryClient,
    MailMessageDetailClient,
    MailMessageCommandClient
