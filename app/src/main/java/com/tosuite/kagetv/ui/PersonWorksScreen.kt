package com.tosuite.kagetv.ui

import androidx.compose.runtime.Composable
import com.tosuite.kagetv.data.PersonRef

@Composable
fun PersonWorksScreen(vm: KageViewModel, person: PersonRef) {
    val client = vm.client ?: return
    LocalMediaCollectionView(
        title = person.name,
        breadcrumbPrefix = vm.breadcrumbParentSegments(),
        stateKey = person.id,
        items = vm.personWorks,
        loading = vm.loading,
        initialState = vm.getPersonWorksState(person.id),
        onPersistState = { vm.updatePersonWorksState(person.id, it) },
        posterUrl = { client.posterUrl(it, 260) },
        onItemClick = { vm.navigateTo(Screen.Detail(it)) }
    )
}
