package javax.net.ssl

open class SSLException(message: String? = null) : java.io.IOException(message)
class SSLHandshakeException(message: String? = null) : SSLException(message)
/** The site answered with https, but its certificate is refused (out of date, not signed by one the phone knows, of another name). */
class SSLPeerUnverifiedException(message: String? = null) : SSLException(message)
