package np.com.manjultamrakar.peephole.engine.connection

import java.util.concurrent.ThreadFactory

internal fun daemonThreads(name: String) = ThreadFactory { Thread(it, name).apply { isDaemon = true } }
