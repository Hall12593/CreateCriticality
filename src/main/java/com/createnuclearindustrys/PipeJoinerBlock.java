package com.createnuclearindustrys;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.PipeBlock;

/**
 * An Industrial Pipe with a bolted transition collar: it joins pipes of any paint, so two lines
 * painted apart can meet without repainting either. It takes no paint itself.
 */
public class PipeJoinerBlock extends IndustrialPipeBlock {

    public static final MapCodec<PipeJoinerBlock> CODEC = simpleCodec(PipeJoinerBlock::new);

    public PipeJoinerBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends PipeBlock> codec() {
        return CODEC;
    }
}
