package javax.net.ssl

open class SSLException(message: String? = null, cause: Throwable? = null) : java.io.IOException(message, cause)
class SSLHandshakeException(message: String? = null, cause: Throwable? = null) : SSLException(message, cause)
/** The site answered with https, but its certificate is refused (out of date, not signed by one the phone knows, of another name). */
class SSLPeerUnverifiedException(message: String? = null) : SSLException(message)
