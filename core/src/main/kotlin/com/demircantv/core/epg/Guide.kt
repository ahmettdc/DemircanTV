package com.demircantv.core.epg

/** One entry of a channel's schedule. Times are epoch milliseconds. */
data class Programme(
    val start: Long,
    val stop: Long,
    val title: String,
    val subtitle: String? = null,
    val description: String? = null,
    val category: String? = null,
) {
    fun isOn(at: Long): Boolean = at in start until stop

    /** How much of it has gone by at [at], 0 to 1. */
    fun progress(at: Long): Float = if (stop <= start) 0f else ((at - start).toFloat() / (stop - start)).coerceIn(0f, 1f)
}

/** Schedules by channel id; each list is sorted by start and has no overlaps. */
class Guide(
    val byChannel: Map<String, List<Programme>>,
    /** When it was downloaded; 0 for none. */
    val fetchedAt: Long = 0,
) {
    val isEmpty: Boolean get() = byChannel.isEmpty()
    val channelCount: Int get() = byChannel.size

    fun programmes(channelId: String): List<Programme> = byChannel[channelId].orEmpty()

    fun has(channelId: String): Boolean = byChannel.containsKey(channelId)

    /** What is on at [at], if the schedule says. */
    fun now(channelId: String, at: Long): Programme? {
        val list = byChannel[channelId] ?: return null
        val i = lastStartingBy(list, at)
        return list.getOrNull(i)?.takeIf { it.isOn(at) }
    }

    /** The first programme that starts after [at]. */
    fun next(channelId: String, at: Long): Programme? {
        val list = byChannel[channelId] ?: return null
        return list.getOrNull(lastStartingBy(list, at) + 1)
    }

    /** Programmes that overlap [from, to). */
    fun between(channelId: String, from: Long, to: Long): List<Programme> {
        val list = byChannel[channelId] ?: return emptyList()
        val first = lastStartingBy(list, from).coerceAtLeast(0)
        val out = ArrayList<Programme>()
        for (i in first until list.size) {
            val p = list[i]
            if (p.start >= to) break
            if (p.stop > from) out += p
        }
        return out
    }

    /** Every time moved by [ms] (a list whose clock is off by an hour or two). */
    fun shifted(ms: Long): Guide = if (ms == 0L) this else
        Guide(byChannel.mapValues { (_, list) -> list.map { it.copy(start = it.start + ms, stop = it.stop + ms) } }, fetchedAt)

    /** Index of the last programme that starts at or before [at]; -1 if none does. */
    private fun lastStartingBy(list: List<Programme>, at: Long): Int {
        var lo = 0
        var hi = list.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].start <= at) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    companion object {
        val EMPTY = Guide(emptyMap())

        /** Sorts each channel's programmes, drops empty and repeated ones, and trims overlaps. */
        fun of(raw: Map<String, List<Programme>>, fetchedAt: Long = 0): Guide {
            val out = HashMap<String, List<Programme>>(raw.size)
            for ((id, list) in raw) {
                val sorted = list.filter { it.stop > it.start && it.title.isNotBlank() }.sortedBy { it.start }
                val clean = ArrayList<Programme>(sorted.size)
                for (p in sorted) {
                    val last = clean.lastOrNull()
                    when {
                        last == null -> clean += p
                        p.start == last.start -> Unit // the same slot twice: the first wins
                        p.start < last.stop -> {
                            clean[clean.size - 1] = last.copy(stop = p.start)
                            clean += p
                        }
                        else -> clean += p
                    }
                }
                if (clean.isNotEmpty()) out[id] = clean
            }
            return Guide(out, fetchedAt)
        }
    }
}
