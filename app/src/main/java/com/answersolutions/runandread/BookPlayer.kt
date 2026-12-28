package com.answersolutions.runandread

import com.answersolutions.runandread.data.model.Bookmark

interface BookPlayer {
    fun onPlay(source: Int)
    fun onPlayFromBookmark(position: Int)
    fun onStopSpeaking()
    fun onFastForward()
    fun onRewind()
    fun onUserChangePosition(value: Float)
    /** Takes effect right away and keeps the play/pause state. The callback's book already has it. */
    fun onSpeedChange(speed: Float)
    fun onSaveBookmark()
    fun onDeleteBookmark(bookmark: Bookmark)
    fun onClose()

    fun currentTimeElapsed(): Long
}