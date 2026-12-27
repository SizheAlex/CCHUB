package com.nextv.launcher;

/**
 * 临界阻尼弹簧。连按改目标时保留当前速度，位移不会每次从静止重新加速。
 */
final class Chase {
    /** 首页横滑、片库换焦，接近 Aerial 磁贴焦点弹簧。 */
    static final float FOCUS = 420f;
    /** 筛选收起、搜索整页平移这类大位移。 */
    static final float SLIDE = 280f;

    float value;
    float velocity;
    float target;

    void snap(float next) {
        value = next;
        target = next;
        velocity = 0f;
    }

    void aim(float next) {
        target = next;
    }

    boolean settled() {
        return Math.abs(value - target) <= 0.4f && Math.abs(velocity) <= 6f;
    }

    boolean step(float dt, float stiffness) {
        if (settled()) {
            value = target;
            velocity = 0f;
            return false;
        }
        if (dt <= 0f) {
            dt = 0.016f;
        } else if (dt > 0.032f) {
            dt = 0.032f;
        }
        float omega = (float) Math.sqrt(stiffness);
        float x = value - target;
        float exp = (float) Math.exp(-omega * dt);
        float slope = velocity + omega * x;
        value = target + (x + slope * dt) * exp;
        velocity = (velocity - omega * slope * dt) * exp;
        if (settled()) {
            value = target;
            velocity = 0f;
            return false;
        }
        return true;
    }
}
