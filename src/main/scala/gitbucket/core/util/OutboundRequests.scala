package gitbucket.core.util

import gitbucket.core.service.SystemSettingsService.{WebHook, WebHookBlockPrivateAddress, WebHookWhitelist}
import org.apache.http.HttpHost
import org.apache.http.client.protocol.HttpClientContext
import org.apache.http.config.{RegistryBuilder, SocketConfig}
import org.apache.http.conn.socket.{ConnectionSocketFactory, PlainConnectionSocketFactory}
import org.apache.http.conn.ssl.SSLConnectionSocketFactory
import org.apache.http.conn.{DnsResolver, HttpClientConnectionManager, HttpClientConnectionOperator}
import org.apache.http.conn.ManagedHttpClientConnection
import org.apache.http.impl.conn.{
  BasicHttpClientConnectionManager,
  DefaultHttpClientConnectionOperator,
  SystemDefaultDnsResolver
}
import org.apache.http.protocol.HttpContext
import org.slf4j.LoggerFactory

import java.net.{InetAddress, InetSocketAddress}
import java.util.concurrent.ConcurrentHashMap
import scala.util.Try

/**
 * Checks outgoing requests to user-supplied URLs (webhooks, clone from URL) against the private address settings,
 * and logs what happens to them. Everything is logged by this one logger, so it can be routed to its own log.
 */
object OutboundRequests {

  private val logger = LoggerFactory.getLogger("gitbucket.core.util.OutboundRequests")

  /** The same warning is logged at most once in this interval. */
  private val WarningIntervalMillis = 60 * 60 * 1000L
  private val MaxRememberedWarnings = 10000
  private val lastWarnings = new ConcurrentHashMap[String, java.lang.Long]()

  /** Thrown when a request is blocked; an IllegalArgumentException like the "Illegal address" error it replaces. */
  class BlockedAddressException(message: String) extends IllegalArgumentException(message)

  /**
   * Whether a request to the host is allowed. Requests to private addresses are logged: allowed ones because
   * blocking is off, and blocked ones. `target` describes the request, e.g. "webhook of repository root/test".
   */
  def isAllowed(settings: WebHook, host: String, target: => String): Boolean = {
    if (!settings.blockPrivateAddress) {
      // The client reports unknown hosts itself
      if (Try(HttpClientUtil.isPrivateAddress(host)).getOrElse(false)) {
        warnAtMostHourly(s"Allowed request to private address $host, blocking private addresses is off: $target")
      }
      true
    } else {
      isAllowed(settings, host, InetAddress.getAllByName(host).toSeq, target)
    }
  }

  /**
   * Whether a request to the host, which resolved to the addresses, is allowed while private addresses are blocked:
   * every private address must be on the whitelist, by itself or by the host.
   */
  private[util] def isAllowed(
    settings: WebHook,
    host: String,
    addresses: Seq[InetAddress],
    target: => String
  ): Boolean = {
    def whitelisted(address: InetAddress): Boolean =
      settings.whitelist.exists { range =>
        Seq(host, address.getHostAddress).exists(value => Try(HttpClientUtil.inIpRange(range, value)).getOrElse(false))
      }
    val allowed = addresses.forall(address => !HttpClientUtil.isPrivateAddress(address) || whitelisted(address))
    if (!allowed) {
      warnAtMostHourly(s"Blocked request to private address $host: $target")
    }
    allowed
  }

  /**
   * A connection manager for an HttpClient that sends requests to a user-supplied URL. While private addresses are
   * blocked, it checks the addresses a host resolves to when it connects, so the client connects only to checked
   * addresses: a host that resolves to another address than at the check by [[isAllowed]], or a redirect to a private
   * address, is blocked as well. Connections through a proxy are not checked here; the proxy resolves the host.
   */
  def connectionManager(settings: WebHook, target: => String): HttpClientConnectionManager = {
    val registry = RegistryBuilder
      .create[ConnectionSocketFactory]()
      .register("http", PlainConnectionSocketFactory.getSocketFactory)
      .register("https", SSLConnectionSocketFactory.getSystemSocketFactory)
      .build()
    val proxied = new DefaultHttpClientConnectionOperator(registry, null, null)
    val direct =
      if (!settings.blockPrivateAddress) proxied
      else {
        val checkingResolver = new DnsResolver {
          override def resolve(host: String): Array[InetAddress] = {
            val addresses = SystemDefaultDnsResolver.INSTANCE.resolve(host)
            if (!isAllowed(settings, host, addresses.toSeq, target)) {
              throw new BlockedAddressException(s"Illegal address: $host")
            }
            addresses
          }
        }
        new DefaultHttpClientConnectionOperator(registry, null, checkingResolver)
      }
    val operator = new HttpClientConnectionOperator {
      override def connect(
        conn: ManagedHttpClientConnection,
        host: HttpHost,
        localAddress: InetSocketAddress,
        connectTimeout: Int,
        socketConfig: SocketConfig,
        context: HttpContext
      ): Unit = {
        val route = HttpClientContext.adapt(context).getHttpRoute
        val viaProxy = route != null && route.getProxyHost != null
        (if (viaProxy) proxied else direct).connect(conn, host, localAddress, connectTimeout, socketConfig, context)
      }

      override def upgrade(conn: ManagedHttpClientConnection, host: HttpHost, context: HttpContext): Unit =
        direct.upgrade(conn, host, context)
    }
    new BasicHttpClientConnectionManager(operator, null)
  }

  /** Log the changes an admin made to the settings. */
  def logSettingsChange(before: WebHook, after: WebHook, userName: String): Unit = {
    def overridden(key: String): String =
      ConfigUtil.getConfigSource(key).map(source => s" (no effect, overridden by $source)").getOrElse("")

    if (before.blockPrivateAddress != after.blockPrivateAddress) {
      val message = s"$WebHookBlockPrivateAddress changed from ${before.blockPrivateAddress} to " +
        s"${after.blockPrivateAddress} by $userName${overridden(WebHookBlockPrivateAddress)}"
      if (after.blockPrivateAddress) logger.info(message) else logger.warn(message)
    }
    if (ranges(before) != ranges(after)) {
      logger.info(
        s"$WebHookWhitelist changed from ${format(ranges(before))} to ${format(ranges(after))} by $userName" +
          overridden(WebHookWhitelist)
      )
    }
  }

  /** Log the settings in effect, e.g. at startup. */
  def logSettings(settings: WebHook): Unit = {
    def setBy(key: String): String = ConfigUtil.getConfigSource(key).map(source => s" (set by $source)").getOrElse("")

    val requests = "Requests to private addresses (webhooks, clone from URL)"
    if (settings.blockPrivateAddress) {
      logger.info(
        s"$requests are blocked${setBy(WebHookBlockPrivateAddress)}, " +
          s"whitelist: ${format(ranges(settings))}${setBy(WebHookWhitelist)}"
      )
    } else {
      logger.warn(s"$requests are allowed${setBy(WebHookBlockPrivateAddress)}")
    }
  }

  private def ranges(settings: WebHook): Seq[String] = settings.whitelist.map(_.trim).filter(_.nonEmpty)

  private def format(ranges: Seq[String]): String = if (ranges.isEmpty) "none" else ranges.mkString(", ")

  private def warnAtMostHourly(message: String): Unit = {
    if (lastWarnings.size > MaxRememberedWarnings) {
      lastWarnings.clear()
    }
    val now: java.lang.Long = System.currentTimeMillis
    var log = false
    lastWarnings.compute(
      message,
      (_, last) =>
        if (last == null || now - last >= WarningIntervalMillis) {
          log = true
          now
        } else {
          last
        }
    )
    if (log) {
      logger.warn(message)
    }
  }
}
