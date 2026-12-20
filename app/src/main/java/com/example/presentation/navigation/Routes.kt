package com.example.presentation.navigation

import kotlinx.serialization.Serializable

@Serializable
data object OnboardingRoute

@Serializable
data object HomeSearchRoute

@Serializable
data object PeopleRoute

@Serializable
data object DocumentsRoute

@Serializable
data object PlacesRoute

@Serializable
data object SettingsRoute

@Serializable
data object CameraSearchRoute

@Serializable
data class PhotoDetailRoute(val photoId: Long)

@Serializable
data class PhotoStudioRoute(val photoId: Long)

@Serializable
data object AutoAlbumsRoute

@Serializable
data object SlideshowMakerRoute

@Serializable
data object CollageMakerRoute


