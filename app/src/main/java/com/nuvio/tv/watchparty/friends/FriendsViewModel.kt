package com.nuvio.tv.watchparty.friends

import androidx.lifecycle.ViewModel
import com.nuvio.tv.core.party.PartyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class FriendsViewModel @Inject constructor(
    val friends: FriendsRepository,
    val party: PartyRepository,
) : ViewModel()
