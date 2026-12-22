package dev.hall127.criticality;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Radioactive material breathed in or swallowed, as the dose it is giving in mSv. It adds to the
 * body dose until it fades, far slower than the body recovers from radiation outside.
 */
record InternalDose(float iodine, float caesium, float dust) {
    static final InternalDose NONE = new InternalDose(0f, 0f, 0f);

    static final Codec<InternalDose> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.FLOAT.optionalFieldOf("iodine", 0f).forGetter(InternalDose::iodine),
            Codec.FLOAT.optionalFieldOf("caesium", 0f).forGetter(InternalDose::caesium),
            Codec.FLOAT.optionalFieldOf("dust", 0f).forGetter(InternalDose::dust)
    ).apply(i, InternalDose::new));

    /** Most of each the body can hold: one alone brings mild sickness, all three burns. */
    static final float CAP = 1200f;
    // Half-lives in the body, in real seconds
    private static final float IODINE_HALF_LIFE = 600f;
    private static final float CAESIUM_HALF_LIFE = 1800f;
    private static final float CAESIUM_HALF_LIFE_TREATED = 90f;
    private static final float DUST_HALF_LIFE = 1800f;

    float total() {
        return iodine + caesium + dust;
    }

    /** Takes in this much more, less the fuller the body already is. */
    InternalDose plus(float moreIodine, float moreCaesium, float moreDust) {
        return new InternalDose(fill(iodine, moreIodine), fill(caesium, moreCaesium), fill(dust, moreDust));
    }

    private static float fill(float held, float more) {
        return Math.min(CAP, held + more * Math.max(0f, 1f - held / CAP));
    }

    InternalDose fade(float seconds, boolean prussianBlue) {
        return new InternalDose(fade(iodine, seconds, IODINE_HALF_LIFE),
                fade(caesium, seconds, prussianBlue ? CAESIUM_HALF_LIFE_TREATED : CAESIUM_HALF_LIFE),
                fade(dust, seconds, DUST_HALF_LIFE));
    }

    private static float fade(float held, float seconds, float halfLife) {
        float left = held * (float) Math.pow(0.5, seconds / halfLife);
        return left < 0.0005f ? 0f : left;
    }

    /** A tablet taken soon after still drives out half of the iodine. */
    InternalDose flushIodine() {
        return new InternalDose(iodine * 0.5f, caesium, dust);
    }
}
