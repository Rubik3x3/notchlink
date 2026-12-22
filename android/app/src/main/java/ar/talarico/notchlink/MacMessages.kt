// Sends the Mac what happens on the phone (notifications, calls), in order and without losing any: if the Mac can't be
// reached they wait here until it shows up again. Used by NotificationForwarder; NotchLink calls `flush` when it sees
// the Mac.
package ar.talarico.notchlink

import android.content.Context
import org.json.JSONObject
import java.util.concurrent.Executors

object MacMessages {
    private const val MAX_AGE_MS = 5 * 60 * 1000L  // older news isn't news
    private const val MAX_WAITING = 50

    private class Waiting(val message: JSONObject, val since: Long)

    // One thread: it keeps the order and is the only one that touches `waiting`.
    private val thread = Executors.newSingleThreadExecutor()
    private val waiting = ArrayDeque<Waiting>()

    /** Queues a message for the Mac and tries to send it right away. */
    fun send(context: Context, message: JSONObject) = thread.execute {
        if (waiting.size == MAX_WAITING) waiting.removeFirst()
        waiting.addLast(Waiting(message, System.currentTimeMillis()))
        sendWaiting(context)
    }

    /** Sends whatever was waiting. Call it when the Mac appears; costs nothing if there is nothing to send. */
    fun flush(context: Context) = thread.execute { sendWaiting(context) }

    private fun sendWaiting(context: Context) {
        val oldest = System.currentTimeMillis() - MAX_AGE_MS
        waiting.removeAll { it.since < oldest }
        while (waiting.isNotEmpty()) {
            // The last known Mac, even if it isn't in the list: it may be there and just not have announced itself yet.
            val mac = NotchLink.trustedMac() ?: return
            try {
                Client.notchlink(context, mac, waiting.first().message)
            } catch (_: SendException) {
                // The Mac answered and said no: sending it again won't change that.
            } catch (_: java.io.IOException) {
                return  // not reachable: keep it for the next flush
            }
            waiting.removeFirst()
        }
    }
}
