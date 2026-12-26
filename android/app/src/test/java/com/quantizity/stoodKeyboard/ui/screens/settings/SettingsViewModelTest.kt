package com.quantizity.stoodKeyboard.ui.screens.settings

import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `exposes initial state from repository`() = runTest {
        val repository = mockk<SettingsRepository>()
        val settingsFlow = MutableStateFlow(AppSettings(themeMode = ThemeMode.DARK))
        every { repository.settings } returns settingsFlow

        val viewModel = SettingsViewModel(repository)
        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(ThemeMode.DARK, viewModel.uiState.first().themeMode)
        collectJob.cancel()
    }

    @Test
    fun `setThemeMode delegates update to repository`() = runTest {
        val repository = mockk<SettingsRepository>()
        val settingsFlow = MutableStateFlow(AppSettings(themeMode = ThemeMode.SYSTEM))
        every { repository.settings } returns settingsFlow
        coEvery { repository.setThemeMode(ThemeMode.LIGHT) } just runs

        val viewModel = SettingsViewModel(repository)
        viewModel.setThemeMode(ThemeMode.LIGHT)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.setThemeMode(ThemeMode.LIGHT) }
    }

    @Test
    fun `setSwipeTypingEnabled delegates update to repository`() = runTest {
        val repository = mockk<SettingsRepository>()
        val settingsFlow = MutableStateFlow(AppSettings(swipeTypingEnabled = true))
        every { repository.settings } returns settingsFlow
        coEvery { repository.setSwipeTypingEnabled(false) } just runs

        val viewModel = SettingsViewModel(repository)
        viewModel.setSwipeTypingEnabled(false)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.setSwipeTypingEnabled(false) }
    }
}
