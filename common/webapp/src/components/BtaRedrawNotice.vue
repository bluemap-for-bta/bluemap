<template>
  <Transition name="bta-redraw-notice">
    <div class="bta-redraw-notice" v-if="visible" role="status">
      <p>{{ $t("btaRedraw.text") }}</p>
      <button type="button" @click="visible = false" :aria-label="$t('btaRedraw.close')">✕</button>
    </div>
  </Transition>
</template>

<script>
// BlueMap for BTA: shown while the server redraws the maps with a new resource pack (areas still in flat placeholder
// colours fill in as they're redrawn). Closing only hides it for this page view.
export default {
  name: "BtaRedrawNotice",
  data() {
    return {
      visible: true
    }
  }
}
</script>

<style lang="scss">
@import "/src/scss/variables.scss";

.bta-redraw-notice {
  position: fixed;
  bottom: 1em;
  left: 50%;
  transform: translateX(-50%);

  pointer-events: auto;

  box-sizing: border-box;
  width: calc(100% - 2em);
  max-width: 30em;
  display: flex;
  align-items: center;

  filter: drop-shadow(1px 1px 3px #0008);

  background-color: var(--theme-bg);
  color: var(--theme-fg);

  &-enter-active, &-leave-active {
    transition: opacity 0.3s;
  }

  &-enter-from, &-leave-to {
    opacity: 0;
  }

  > p {
    flex: 1;
    margin: 0;
    padding: 0.6em 1em;
    font-size: 0.8em;
    line-height: 1.4em;
  }

  > button {
    align-self: stretch;
    font: inherit;
    color: inherit;
    cursor: pointer;
    padding: 0 1em;
    border: none;
    background-color: transparent;

    &:hover {
      background-color: var(--theme-bg-hover);
    }
  }

  @media (max-width: $mobile-break) {
    bottom: 0.5em;
    width: calc(100% - 1em);
    font-size: 1.1em;
  }
}
</style>
