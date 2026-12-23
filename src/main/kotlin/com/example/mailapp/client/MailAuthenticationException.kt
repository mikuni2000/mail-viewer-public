package com.example.mailapp.client

class MailAuthenticationException : MailClientException {
    constructor(message: String?) : super(message)
    constructor(message: String?, cause: Throwable?) : super(message, cause)
}
