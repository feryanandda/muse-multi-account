package com.fery.musemulti

object AccountRegistry {
    /** Halaman yang dibuka di tiap akun. Ganti di sini kalau alamat Muse berubah. */
    const val START_URL = "https://muse.ai/"

    const val ACTION_WIPE = "com.fery.musemulti.WIPE_ACCOUNT"
    const val EXTRA_SLOT = "slot"

    val classes: List<Class<out MuseActivity>> = listOf(Acc0::class.java, Acc1::class.java, Acc2::class.java, Acc3::class.java, Acc4::class.java, Acc5::class.java, Acc6::class.java, Acc7::class.java, Acc8::class.java, Acc9::class.java)

    val MAX: Int get() = classes.size

    fun activityClass(slot: Int): Class<out MuseActivity> = classes[slot]
}
