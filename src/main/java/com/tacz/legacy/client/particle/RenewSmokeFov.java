package com.tacz.legacy.client.particle;

import com.tacz.legacy.client.event.FirstPersonFovHooks;

/** Shared FP birth/render FOV sampling; no projection or GL state mutation. */
public final class RenewSmokeFov {
 private RenewSmokeFov() {}
 public static float currentScale() {
  return RenewSmokeMath.fovScale(FirstPersonFovHooks.getLastWorldFov(),FirstPersonFovHooks.getLastItemModelFov());
 }
}