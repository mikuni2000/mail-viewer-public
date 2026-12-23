package com.example.mailapp.service.cache

import com.example.mailapp.dto.DomainInfoDto
import java.time.Duration

/**
 * ドメイン情報（RDAP/WHOIS）キャッシュサービス。
 * 将来のRedis等の外部キャッシュストア移行を見据え、
 * スライディング有効期限（取得時のTTL延長）に対応したインターフェースを提供します。
 */
interface DomainInfoCacheService {

    /**
     * 指定されたドメインのキャッシュ情報を取得します。
     *
     * @param domain ドメイン名（登録可能ドメインなど）
     * @return キャッシュされたドメイン情報。存在しないか期限切れの場合は null
     */
    fun get(domain: String?): DomainInfoDto?

    /**
     * 指定されたドメインのキャッシュ情報を取得し、キャッシュが存在した場合は
     * 指定された有効期限でスライディング延長します。
     *
     * @param domain ドメイン名
     * @param slidingTtl 延長する有効期限
     * @return キャッシュされたドメイン情報。存在しないか期限切れの場合は null
     */
    fun get(domain: String?, slidingTtl: Duration?): DomainInfoDto?

    /**
     * 指定されたドメインの情報をデフォルトの有効期限でキャッシュに保存します。
     *
     * @param domain ドメイン名
     * @param domainInfo 保存するドメイン情報
     */
    fun put(domain: String?, domainInfo: DomainInfoDto?)

    /**
     * 指定された有効期限でドメイン情報をキャッシュに保存します。
     *
     * @param domain ドメイン名
     * @param domainInfo 保存するドメイン情報
     * @param ttl 有効期限
     */
    fun put(domain: String?, domainInfo: DomainInfoDto?, ttl: Duration?)

    /**
     * 指定されたドメインのキャッシュを無効化（単一破棄）します。
     *
     * @param domain ドメイン名
     */
    fun evict(domain: String?)

    /**
     * 全てのドメイン情報キャッシュを破棄します。
     */
    fun clear()
}
