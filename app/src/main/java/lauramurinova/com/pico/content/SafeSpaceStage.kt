package lauramurinova.com.pico.content

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.GaussianSplattingComponent
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.GaussianSplattingResource
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView

private const val BACKDROP_RADIUS_METERS = 500f
private val BACKDROP_COLOR = Color4(0.04f, 0.05f, 0.12f, 1f) // calm deep night-blue

// Full-style Stages provide zero lighting by default (per PICO's Stage docs). Gaussian splats
// are self-illuminating so they don't need it, but the dog is a regular PBR mesh that does —
// without this, it renders essentially black/invisible. A flat neutral light stands in for a
// proper environment map; it's not scene-accurate, just enough for the model to read visually.
private const val ENVIRONMENT_LIGHT_INTENSITY = 3f

// Directly in front of where the user starts (guaranteed in view regardless of the splat's own
// coordinate frame) — closer than the UI panel (~1.75m) so it sits in front of it, and near
// floor level (the dog's local bounding box is ~1m tall centered on its origin).
private val DOG_POSITION = Vector3(0f, 0.2f, -1.0f)

/**
 * Renders the Marble-generated world as a real Gaussian-splat point cloud (loaded from the
 * downloaded .spz file), placed at the origin so the user stands inside the generated space
 * with correct depth/parallax as they move. A large solid-color sphere sits behind the splat as
 * a fallback backdrop, so wandering past the splat's generated bounds (it has a limited capture
 * volume) shows a calm color instead of gaps or void.
 */
@Composable
fun SafeSpaceStage() {
    val file = SafeSpaceState.splatFile.value ?: return

    SpatialView(
        initial = { content, _ ->
            val backdropMaterial = UnlitMaterial.create().apply {
                setBaseColor(BACKDROP_COLOR)
                setCullingMode(MaterialCullingMode.FRONT)
            }
            val backdrop = ModelEntity(
                mesh = MeshResource.createSphere(BACKDROP_RADIUS_METERS),
                material = backdropMaterial,
            )
            content.addEntity(backdrop)

            val lightBitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
                eraseColor(android.graphics.Color.rgb(217, 209, 191)) // soft neutral white
            }
            val lightEntity = Entity()
            lightEntity.components[StageEnvironmentLightingComponent::class.java] =
                StageEnvironmentLightingComponent(
                    ImageBasedLightSource.Single(TextureResource.create(lightBitmap)),
                    ENVIRONMENT_LIGHT_INTENSITY,
                )
            content.addEntity(lightEntity)

            val gsResource = GaussianSplattingResource(file.absolutePath, LoadType.FROM_STORAGE)
            val splatEntity = Entity()
            splatEntity.components[GaussianSplattingComponent::class.java] =
                GaussianSplattingComponent().apply { gaussianSplattingResource = gsResource }
            content.addEntity(splatEntity)

            SafeSpaceState.dogModelFile.value?.let { dogFile ->
                val dog = Entity.loadSuspend(uriString = "file://${dogFile.absolutePath}")
                dog.components[TransformComponent::class.java]?.setPosition(DOG_POSITION)
                makeUnlit(dog)
                content.addEntity(dog)
            }
        }
    )
}

// Tripo's export uses standard glTF metallic/roughness defaults (1.0/1.0), meant to be
// modulated by an ORM texture — physically correct, but under our minimal flat environment
// light it reads as a textureless blob (no lighting variation for a metallic surface to
// reflect). Force each material to Unlit using its own baseColorTexture, so the actual photo
// texture always shows regardless of scene lighting quality.
private fun makeUnlit(entity: Entity) {
    entity.components[ModelComponent::class.java]?.let { modelComponent ->
        val materials = modelComponent.materials
        for (i in 0 until materials.size) {
            val original = materials[i] as? PhysicallyBasedMaterial ?: continue
            materials[i] = UnlitMaterial.create().apply {
                setBaseColorTexture(original.getBaseColorTexture())
            }
        }
    }
    entity.getChildren().forEach { makeUnlit(it) }
}
