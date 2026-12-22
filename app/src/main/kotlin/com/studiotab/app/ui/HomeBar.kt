package com.studiotab.app.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/** Les grandes parties de l'appli, en bas des écrans d'accueil. */
enum class HomeTab(val label: String) { SONGS("Morceaux"), LISTS("Listes"), CATALOG("Catalogue"), PLUGPRO("Plug Pro") }

@Composable
fun HomeBar(current: HomeTab, onSelect: (HomeTab) -> Unit) {
    NavigationBar {
        for (tab in HomeTab.entries) {
            val icon = when (tab) {
                HomeTab.SONGS -> Icons.Default.Home
                HomeTab.LISTS -> Icons.AutoMirrored.Filled.List
                HomeTab.CATALOG -> Icons.Default.Search
                HomeTab.PLUGPRO -> Icons.Default.Build
            }
            NavigationBarItem(
                selected = tab == current,
                onClick = { onSelect(tab) },
                icon = { Icon(icon, contentDescription = null) },
                label = { Text(tab.label, maxLines = 1) },
            )
        }
    }
}
