package com.nimaa.hidara.display
fun main() {
    fun m(id: Int, hz: Float, w: Int = 1080, h: Int = 2400) = RefreshMode(id,w,h,hz)
    val a=m(1,60f); val b=m(2,120f); val c=m(3,144f); val d=m(4,90f)
    val cases = listOf(
        Triple(a,listOf(a,b,c,d),c),
        Triple(c,listOf(a,b,c,d),c),
        Triple(a,listOf(a,b,d),b),
        Triple(a,listOf(a,d),d),
        Triple(a,listOf(a),a),
        Triple(a,emptyList(),a),
        Triple(a,listOf(a,b,m(5,144f,1440)),b),
        Triple(a,listOf(a,m(5,143.98f)),m(5,143.98f)),
        Triple(a,listOf(a,m(5,144.1f)),m(5,144.1f)),
        Triple(a,listOf(a,c,m(5,165f)),c),
        Triple(a,listOf(a,m(5,165f)),a),
        Triple(m(5,165f),listOf(m(5,165f),m(6,180f)),m(5,165f)),
        Triple(a,listOf(a,m(5,Float.NaN),m(6,-1f),b),b),
        Triple(c,listOf(a,c,m(7,144f)),c)
    )
    cases.forEachIndexed { i,(current,modes,expected) -> check(preferredMode(current,modes)==expected) { "case ${i+1}" } }
    println("${cases.size}/${cases.size} refresh-mode policy checks passed")
}
