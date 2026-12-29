package com.ztftrue.music.play

import com.ztftrue.music.play.manager.LibraryCounts
import com.ztftrue.music.sqlData.model.MusicItem
import org.junit.Test
import kotlin.system.measureNanoTime

class QueueToolsTest {
    private fun song(i: Int) = MusicItem(null,i.toLong(),"Song $i","",i*1000L,"",
        "Album ${i%500}",(i%500).toLong(),"Artist ${i%100}",(i%100).toLong(),"rock",1,2000+i%20,1)
    @Test fun spacedOrderKeepsOccurrencesAndAnchor() {
        val artists = listOf("A","A","B","C","B","a")
        for (seed in 1L..100) {
            val indices = shuffleIndices(artists,seed,5,true)
            check(indices.first()==5 && indices.sorted()==artists.indices.toList())
            check(indices.contentEquals(shuffleIndices(artists,seed,5,true)))
            check(indices.toList().zipWithNext().none { (i,j) -> artists[i].equals(artists[j],true) })
        }
        check(shuffleIndices(List(50){"a"},9,-1,true).toSet().size==50)
        check(shuffleIndices(emptyList(),42,-1,false).isEmpty())
    }

    @Test fun dynamicRulesUseCurrentLibraryAndCounts() {
        val tracks = (1..400).map(::song)
        val counts = mapOf(1L to 4L,5L to 20L)
        check(SmartRule(3,"ROCK",1).select(tracks,counts).single().id == 5L)
        check(SmartRule(2,"",400).select(tracks,counts).size == 398)
        check(SmartRule(1,"",400).select(tracks,counts).size == 101)
        check(SmartRule(4,"",1).select(tracks,counts).first().year == 2019)
        val rule = SmartRule(0,"A,B",100)
        check(SmartRule.parse(rule.encode())==rule)
        check(runCatching { SmartRule.parse("7,50,bad") }.isFailure)
    }

    @Test fun albumIndexMatchesScan() {
        val tracks = (1..20000).map(::song)
        val ids = List(500) { setOf(it.toLong()) }
        var expected = emptyList<Int>()
        var actual = emptyList<Int>()
        val old = measureNanoTime {
            expected = ids.map { group -> tracks.count { it.albumId in group } }
        }
        val new = measureNanoTime {
            val index = LibraryCounts(tracks,false)
            actual = ids.map { index.count(it,"","") }
        }
        check(expected == actual && actual.sum()==tracks.size)
        println("20k songs 500 albums scan=${old/1e6}ms indexed=${new/1e6}ms")
        val merged = LibraryCounts(tracks,true)
        check(merged.count(setOf(1,2),"album 1","Artist 1")==80)
        check(merged.count(setOf(1,2),"album 3","Unknown")==120)
        check(merged.count(setOf(1,2),"album 3","Other")==80)
    }
}
