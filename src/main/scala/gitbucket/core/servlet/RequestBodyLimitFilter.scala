package gitbucket.core.servlet

import gitbucket.core.service.SystemSettingsService

import javax.servlet.*
import javax.servlet.http.{HttpServletRequest, HttpServletResponse}

/**
 * Limits form bodies (`application/x-www-form-urlencoded`) to `upload.maxFileSize`.
 *
 * Scalatra reads such a body into memory by itself, without a limit, when the container hasn't parsed it (PATCH and
 * DELETE, or a form above the container's own limit), already in the first filter of every request. So the size has
 * to be known before: 413 above the limit, 411 for a chunked body.
 */
class RequestBodyLimitFilter extends Filter with SystemSettingsService {

  override def init(filterConfig: FilterConfig): Unit = {}

  override def destroy(): Unit = {}

  override def doFilter(req: ServletRequest, res: ServletResponse, chain: FilterChain): Unit = {
    val request = req.asInstanceOf[HttpServletRequest]
    val response = res.asInstanceOf[HttpServletResponse]
    val isForm =
      Option(request.getContentType).exists(
        _.split(";").head.trim.equalsIgnoreCase("application/x-www-form-urlencoded")
      )
    if (!isForm) chain.doFilter(req, res)
    else if (request.getHeader("Transfer-Encoding") != null) response.setStatus(HttpServletResponse.SC_LENGTH_REQUIRED)
    else if (request.getContentLengthLong > loadSystemSettings().upload.maxFileSize)
      response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE)
    else chain.doFilter(req, res)
  }
}
