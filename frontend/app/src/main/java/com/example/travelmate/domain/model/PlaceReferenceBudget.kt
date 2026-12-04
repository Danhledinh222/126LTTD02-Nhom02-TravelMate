package com.example.travelmate.domain.model

/** An editorial allowance in whole VND for one visitor. Never an official fare or a trip expense. */
data class PlaceReferenceBudget(val minVndPerPerson: Int, val maxVndPerPerson: Int, val includes: String)
