package coop;

/** Adapts the early Alpha remote player's three-tick corrections to server mobs. */
final class AlphaMobMotion {
    double x, y, z;
    float yaw, pitch, body, stride, phase;
    private double targetX, targetY, targetZ;
    private float targetYaw, targetPitch, targetBody;
    private int remaining;
    private boolean initialized;

    static double wirePosition(double value) { return Math.floor(value * 32) / 32; }

    private static float wireAngle(float angle) {
        return ((int) (angle * 256 / 360) & 255) * (360f / 256);
    }

    void receive(double x, double y, double z, float yaw, float pitch, float body) {
        boolean preview = BuildProfile.REWRITE;
        if (!preview) {
            x = wirePosition(x);
            y = wirePosition(y);
            z = wirePosition(z);
            yaw = wireAngle(yaw);
            pitch = wireAngle(pitch);
            body = wireAngle(body);
        }
        if (initialized && targetX == x && targetY == y && targetZ == z
                && targetYaw == yaw && targetPitch == pitch && targetBody == body) return;
        targetX = x;
        targetY = y;
        targetZ = z;
        targetYaw = yaw;
        targetPitch = pitch;
        targetBody = body;
        if (!initialized || Math.abs(targetX - this.x) > 8 || Math.abs(targetY - this.y) > 8
                || Math.abs(targetZ - this.z) > 8) {
            this.x = targetX;
            this.y = targetY;
            this.z = targetZ;
            this.yaw = targetYaw;
            this.pitch = targetPitch;
            this.body = targetBody;
            remaining = 0;
            stride = 0;
            initialized = true;
        } else remaining = preview ? 1 : 3;
    }

    void tick() {
        double dx = 0, dz = 0;
        if (remaining > 0) {
            dx = (targetX - x) / remaining;
            dz = (targetZ - z) / remaining;
            x += dx;
            y += (targetY - y) / remaining;
            z += dz;
            yaw += angleDelta(yaw, targetYaw) / remaining;
            pitch += angleDelta(pitch, targetPitch) / remaining;
            body += angleDelta(body, targetBody) / remaining;
            remaining--;
        }
        float movement = (float) Math.min(1, Math.sqrt(dx * dx + dz * dz) * 4);
        stride += (movement - stride) * .4f;
        phase += stride;
    }

    private static float angleDelta(float from, float to) {
        return (float) Math.IEEEremainder(to - from, 360);
    }
}
