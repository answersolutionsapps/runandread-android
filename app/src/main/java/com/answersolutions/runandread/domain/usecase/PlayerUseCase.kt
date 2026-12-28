package com.answersolutions.runandread.domain.usecase

import com.answersolutions.runandread.BookPlayer
import com.answersolutions.runandread.data.repository.PlaybackState
import kotlinx.coroutines.flow.Flow

interface PlayerUseCase {
    suspend fun play()
    suspend fun pause()
    suspend fun fastForward()
    suspend fun fastRewind()
    suspend fun seekTo(position: Long)
    suspend fun setSpeed(speed: Float)
    fun getCurrentPosition(): Flow<Long>
    fun getPlaybackState(): Flow<PlaybackState>
    fun setBookPlayer(player: BookPlayer)
    fun getCurrentTimeElapsed(): Long
}