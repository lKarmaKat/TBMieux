package dev.karmakat.tbmieux.testutil

import dev.karmakat.tbmieux.domain.GeoPoint
import dev.karmakat.tbmieux.domain.VehicleFeed
import dev.karmakat.tbmieux.domain.VehiclePosition
import dev.karmakat.tbmieux.domain.VehiclePositionSource
import java.time.Instant

/** Flux de positions en mémoire : [feed] est modifiable en cours de test, [calls] compte les lectures. */
class FakeVehiclePositions(var feed: VehicleFeed = VehicleFeed()) : VehiclePositionSource {
    var calls = 0

    override suspend fun current(): VehicleFeed {
        calls++
        return feed
    }
}

fun vehicle(id: String, lineRef: String, directionRef: String, timestamp: Instant) =
    VehiclePosition(id, lineRef, directionRef, GeoPoint(44.84, -0.64), null, timestamp, null)
