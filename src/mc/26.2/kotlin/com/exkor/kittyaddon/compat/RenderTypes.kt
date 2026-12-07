package com.exkor.kittyaddon.compat

import net.minecraft.client.renderer.rendertype.RenderSetup

enum class OitMode {
    FILLED, LINES, FILLED_THROUGH_WALLS, CIRCLE_FILLED_THROUGH_WALLS, LINES_THROUGH_WALLS;
}


fun RenderSetup.RenderSetupBuilder.withOit(mode: OitMode): RenderSetup.RenderSetupBuilder {
    // 26.2 has no OIT pipeline sets, so the render types use the plain pipelines only and
    // MixinSubmitNodeCollection routes them into phases drawn after translucent terrain.
    return this
}
