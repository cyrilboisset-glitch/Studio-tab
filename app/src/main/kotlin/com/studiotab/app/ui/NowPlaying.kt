package com.studiotab.app.ui

/** La place du morceau ouvert dans la liste que l'on joue. */
data class NowPlayingList(val name: String, val position: Int, val size: Int, val hasPrevious: Boolean, val hasNext: Boolean)
