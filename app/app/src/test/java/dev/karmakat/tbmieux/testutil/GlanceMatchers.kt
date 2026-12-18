package dev.karmakat.tbmieux.testutil

import androidx.glance.EmittableImage
import androidx.glance.testing.GlanceNodeMatcher
import androidx.glance.testing.unit.MappedNode

/** Nœud Glance qui est une image (par exemple la flèche du bouton d'actualisation). */
val isImage = GlanceNodeMatcher<MappedNode>("image") { it.value.emittable is EmittableImage }
