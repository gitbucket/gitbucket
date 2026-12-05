package gitbucket.core.scalatra

import org.scalatra.{FlashMap, FlashMapSupport, ScalatraBase}

import javax.servlet.http.{HttpServletRequest, HttpServletResponse}

/**
 * Changes Scalatra's `org.scalatra.FlashMapSupport` (3.2.1) so that a request creates an HTTP session only when it
 * writes the flash map. Scalatra reads the stored map through `session` at the start of every request, which creates a
 * session, and stores the map at the end, also an empty one. The change might belong in Scalatra as well; if a
 * Scalatra release gets it, this trait can go.
 *
 *  - Before Scalatra's `handle` runs, the request gets the map from an existing session, or a new map. Scalatra's
 *    `flash` then uses it and doesn't touch the session.
 *  - A new map stores itself in the session (creating the session) on its first `flash(key) = value`, so the session
 *    cookie is set before a redirect commits the response. `flash.now` doesn't create a session.
 *  - At the end of the request, the map is stored in an existing session, or in a new one only if it still has entries
 *    (`flash.now` with `keep()`).
 *
 * Mix it in after `FlashMapSupport`, which stays a parent of `ControllerBase`: plugins compiled against it keep
 * working.
 */
trait FlashMapSessionSupport extends FlashMapSupport { this: ScalatraBase =>
  import FlashMapSupport.SessionKey

  abstract override def handle(req: HttpServletRequest, res: HttpServletResponse): Unit = {
    if (req.getAttribute(SessionKey) == null) {
      val stored = Option(req.getSession(false)).flatMap(s => Option(s.getAttribute(SessionKey))).collect {
        case map: FlashMap => map
      }
      req.setAttribute(SessionKey, stored.getOrElse(new FlashMapSessionSupport.NewFlashMap(req)))
    }
    super.handle(req, res)
  }

  override def flashMapSetSession(f: FlashMap): Unit = {
    f match {
      case map: FlashMapSessionSupport.NewFlashMap => map.clearRequest()
      case _                                       =>
    }
    try {
      // A session could end during the request
      sessionOption match {
        case Some(s)                  => s.setAttribute(SessionKey, f)
        case None if f.toSet.nonEmpty => session.setAttribute(SessionKey, f)
        case None                     =>
      }
    } catch {
      case _: Throwable =>
    }
  }
}

object FlashMapSessionSupport {

  /** A flash map that was not in the session yet: stores itself there on the first write. */
  private[scalatra] class NewFlashMap(@transient @volatile private var request: HttpServletRequest) extends FlashMap {

    override def update(key: String, value: Any): Unit = {
      super.update(key, value)
      val req = request
      if (req != null) {
        request = null
        // After the response is committed, the session cookie can't be sent: the entry is then for this request only.
        try req.getSession.setAttribute(FlashMapSupport.SessionKey, this)
        catch { case _: IllegalStateException => }
      }
    }

    /** Called at the end of the request, so the session doesn't keep a reference to it. */
    private[scalatra] def clearRequest(): Unit = request = null
  }
}
