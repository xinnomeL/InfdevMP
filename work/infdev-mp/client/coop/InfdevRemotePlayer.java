package coop;

import net.minecraft.unmapped.C_40996800;

final class InfdevRemotePlayer {
    final C_40996800 model;
    final EarlySkin skin;
    private final PoseInterpolation motion = new PoseInterpolation();
    private Pose last;

    InfdevRemotePlayer(C_40996800 model, EarlySkin skin, Pose spawn, long now) {
        this.model = model;
        this.skin = skin;
        receive(spawn, now);
    }

    void release() { if (skin != null) skin.release(); }

    void receive(Pose pose, long now) {
        boolean walking = last != null && (last.x != pose.x || last.z != pose.z);
        float stride = walking ? pose.stride : 0;
        float phase = walking || last == null ? pose.phase : last.phase;
        if (last != null && pose.x == last.x && pose.y == last.y && pose.z == last.z
                && pose.yaw == last.yaw && pose.pitch == last.pitch && pose.bodyYaw == last.bodyYaw
                && stride == last.stride && phase == last.phase) return;
        last = new Pose(pose.x, pose.y, pose.z, pose.yaw, pose.pitch, stride, phase, pose.bodyYaw);
        motion.update(new float[] {pose.x, pose.y, pose.z, pose.yaw, pose.pitch, 0, pose.bodyYaw, stride, phase}, now);
    }

    Pose renderPose(long now) {
        float amount = motion.progress(now);
        return new Pose(motion.value(0, amount), motion.value(1, amount), motion.value(2, amount),
            motion.value(3, amount), motion.value(4, amount), motion.value(7, amount),
            motion.value(8, amount), motion.value(6, amount));
    }

    void apply(Pose pose, float delta) {
        // Native entity lighting uses the height of the model's collision box.
        Game.call(model, "m_70517412", (double) pose.x, (double) pose.y, (double) pose.z);
        model.f_74900774 = model.f_80130373 = pose.yaw;
        model.f_45219594 = model.f_03549461 = pose.pitch;
        model.f_14416847 = model.f_21972499 = pose.bodyYaw;
        model.f_47083104 = model.f_18020014 = pose.stride;
        // The native renderer subtracts the remaining fraction of the current stride.
        model.f_00715684 = pose.phase + pose.stride * (1f - delta);
    }
}
