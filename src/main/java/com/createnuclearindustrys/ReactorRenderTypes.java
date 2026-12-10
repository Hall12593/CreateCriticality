package com.createnuclearindustrys;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderType;

/** Render types of our own; extends RenderType only to reach its protected parts. */
public final class ReactorRenderTypes extends RenderType {

    /**
     * Like translucent blocks but writing no depth: particles and rods behind the water are
     * drawn through it instead of hidden.
     */
    public static final RenderType WATER = create("createnuclearindustrys_reactor_water",
            DefaultVertexFormat.BLOCK, VertexFormat.Mode.QUADS, 4096, false, true,
            CompositeState.builder()
                    .setLightmapState(LIGHTMAP)
                    .setShaderState(RENDERTYPE_TRANSLUCENT_SHADER)
                    .setTextureState(BLOCK_SHEET_MIPPED)
                    .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                    .setWriteMaskState(COLOR_WRITE)
                    .createCompositeState(true));

    private ReactorRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int size,
                               boolean crumbling, boolean sort, Runnable setup, Runnable clear) {
        super(name, format, mode, size, crumbling, sort, setup, clear);
    }
}
