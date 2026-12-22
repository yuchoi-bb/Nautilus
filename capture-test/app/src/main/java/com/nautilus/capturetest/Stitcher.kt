package com.nautilus.capturetest

import kotlin.math.abs
import kotlin.math.min

/**
 * 스크롤하며 찍은 화면들의 겹치는 부분을 찾는다. 안드로이드 API를 쓰지 않는다.
 *
 * 화면 한 장은 "행 서명" 배열로 다룬다. 한 행을 [BUCKETS]칸으로 나눠 칸마다 평균 밝기를 담은 것이다.
 */
object Stitcher {
    const val BUCKETS = 48
    private const val ROW_CAP = 10      // 움직이는 광고 같은 일부 행이 결과를 좌우하지 않게 한다
    private const val MATCH_LIMIT = 3.0 // 이보다 다르면 겹치는 곳을 못 찾은 것으로 본다
    private const val SAME_ROW = 1

    sealed class Move {
        /** 화면이 움직이지 않았다(끝에 닿았다). */
        object None : Move()
        /** [px]만큼 아래로 내려갔다. */
        data class By(val px: Int) : Move()
        /** 겹치는 곳을 찾지 못했다. */
        object Unknown : Move()
    }

    private fun rowDiff(a: IntArray, b: IntArray): Int {
        var sum = 0
        for (i in a.indices) sum += abs(a[i] - b[i])
        // 글자 한두 개만 다른 행도 놓치지 않도록 반올림하지 않고 올린다.
        return min(ROW_CAP, (sum + a.size - 1) / a.size)
    }

    /** 두 장에서 위/아래에 똑같이 고정된 행 수 (상단 바, 하단 탭). */
    fun fixedEdges(prev: Array<IntArray>, cur: Array<IntArray>): Pair<Int, Int> {
        val n = prev.size
        var top = 0
        while (top < n && rowDiff(prev[top], cur[top]) <= SAME_ROW) top++
        var bottom = 0
        while (bottom < n - top && rowDiff(prev[n - 1 - bottom], cur[n - 1 - bottom]) <= SAME_ROW) bottom++
        return top to bottom
    }

    private fun cost(prev: Array<IntArray>, cur: Array<IntArray>, from: Int, to: Int, d: Int): Double {
        var sum = 0L
        for (y in from until to - d) sum += rowDiff(prev[y + d], cur[y])
        return sum.toDouble() / (to - d - from)
    }

    /** [expected]: 손가락을 움직인 거리. 비슷한 후보가 여럿이면 여기에 가까운 쪽을 고른다. */
    fun findMove(prev: Array<IntArray>, cur: Array<IntArray>, expected: Int): Move {
        val (top, bottom) = fixedEdges(prev, cur)
        val from = top
        val to = prev.size - bottom
        val len = to - from
        if (len < prev.size / 50) return Move.None

        val stay = cost(prev, cur, from, to, 0)
        // 겹치는 곳이 없을 때: 화면 전체로 보아 거의 그대로면 광고 같은 일부만 바뀐 것이다.
        val notMoved = if (cost(prev, cur, 0, prev.size, 0) < MATCH_LIMIT) Move.None else Move.Unknown
        val maxD = len - maxOf(20, len / 10)
        if (maxD < 1) return notMoved
        val costs = DoubleArray(maxD + 1) { if (it == 0) stay else cost(prev, cur, from, to, it) }
        val best = (1..maxD).minOf { costs[it] }
        if (stay <= best || best >= MATCH_LIMIT) return notMoved
        val d = (1..maxD).filter { costs[it] <= best + 0.02 }.minByOrNull { abs(it - expected) }!!
        return Move.By(d)
    }

    /** 이어 붙일 조각: [frame]번째 장의 [from, to) 행. */
    data class Slice(val frame: Int, val from: Int, val to: Int)

    /**
     * @param moves moves[i] = i번째 장에서 i+1번째 장으로 갈 때의 움직임
     */
    fun plan(frames: List<Array<IntArray>>, moves: List<Move>): List<Slice> {
        val n = frames[0].size
        if (frames.size == 1) return listOf(Slice(0, 0, n))
        // 진짜로 고정된 부분은 모든 장에서 고정이므로 가장 작은 값을 쓴다.
        val edges = frames.zipWithNext { a, b -> fixedEdges(a, b) }
        val top = edges.minOf { it.first }
        val end = n - edges.minOf { it.second }

        val out = mutableListOf(Slice(0, 0, end))
        moves.forEachIndexed { i, move ->
            when (move) {
                is Move.By -> out += Slice(i + 1, maxOf(top, end - move.px), end)
                Move.Unknown -> out += Slice(i + 1, top, end)
                Move.None -> Unit
            }
        }
        if (end < n) out += Slice(frames.size - 1, end, n)
        return out
    }
}
