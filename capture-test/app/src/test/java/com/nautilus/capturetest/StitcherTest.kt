package com.nautilus.capturetest

import com.nautilus.capturetest.Stitcher.Move
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class StitcherTest {
    private val n = Stitcher.BUCKETS
    private val header = Array(80) { y -> IntArray(n) { 40 + (y + it) % 30 } }
    private val footer = Array(60) { y -> IntArray(n) { 90 + (y * it) % 30 } }

    /** 글자 줄 사이에 빈 줄이 섞인 긴 문서. */
    private fun page(rows: Int, seed: Int = 1): Array<IntArray> {
        val r = Random(seed)
        return Array(rows) { y -> if (y / 20 % 2 == 0) IntArray(n) { 255 } else IntArray(n) { r.nextInt(100, 256) } }
    }

    private fun screen(page: Array<IntArray>, at: Int, view: Int = 860) =
        header + page.copyOfRange(at, at + view) + footer

    private fun join(frames: List<Array<IntArray>>, slices: List<Stitcher.Slice>) =
        slices.flatMap { s -> frames[s.frame].slice(s.from until s.to) }.map { it.toList() }

    @Test fun `이어 붙이면 원래 문서가 된다`() {
        val doc = page(2500)
        val frames = listOf(0, 500, 1013, 1500, 1640).map { screen(doc, it) }
        val moves = frames.zipWithNext { a, b -> Stitcher.findMove(a, b, 500) }
        assertEquals(listOf(500, 513, 487, 140).map { Move.By(it) }, moves)
        assertEquals((header + doc + footer).map { it.toList() }, join(frames, Stitcher.plan(frames, moves)))
    }

    @Test fun `움직이지 않으면 끝으로 본다`() {
        val s = screen(page(2000), 300)
        assertEquals(Move.None, Stitcher.findMove(s, s, 500))
    }

    @Test fun `광고가 움직여도 끝을 알아본다`() {
        val a = screen(page(2000), 300)
        val b = a.copyOf().also { f -> for (y in 400 until 500) f[y] = IntArray(n) { 7 } }
        assertEquals(Move.None, Stitcher.findMove(a, b, 500))
    }

    @Test fun `전혀 다른 화면이면 못 찾았다고 한다`() {
        val r = Random(9)
        fun noise() = Array(1000) { IntArray(n) { r.nextInt(256) } }
        assertEquals(Move.Unknown, Stitcher.findMove(noise(), noise(), 500))
    }
}
