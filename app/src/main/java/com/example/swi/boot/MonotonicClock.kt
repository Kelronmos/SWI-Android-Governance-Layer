package com.example.swi.boot

import android.os.SystemClock

interface SwiClock {
    fun monotonicMillis(): Long
    fun wallEpochMillis(): Long
}

class AndroidSwiClock : SwiClock {
    override fun monotonicMillis(): Long = SystemClock.elapsedRealtime()
    override fun wallEpochMillis(): Long = System.currentTimeMillis()
}
