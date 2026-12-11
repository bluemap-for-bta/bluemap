<template>
  <Transition name="bta-pack-card">
    <div class="bta-pack-card" v-if="visible" role="dialog" aria-labelledby="bta-pack-card-title">
      <div class="title" id="bta-pack-card-title">{{ $t("btaPack.title") }}</div>
      <div class="content">
        <p>{{ $t("btaPack.body") }}</p>
        <ol>
          <!-- v-html: only the app's own language strings (btaPack.*) go here, never player or server data -->
          <li v-html="$t('btaPack.step1')"></li>
          <li v-html="$t('btaPack.step2')"></li>
          <li v-html="$t('btaPack.step3')"></li>
        </ol>
        <p>{{ $t("btaPack.done") }}</p>
      </div>
      <div class="actions">
        <button type="button" @click="visible = false">{{ $t("btaPack.close") }}</button>
      </div>
    </div>
  </Transition>
</template>

<script>
// BlueMap for BTA: shown over the map while the server has no client-exported resource pack (placeholder colours).
// Closing only hides it for this page view; it comes back on the next load until a pack is installed.
export default {
  name: "BtaPackCard",
  data() {
    return {
      visible: true
    }
  }
}
</script>

<style lang="scss">
@import "/src/scss/variables.scss";

.bta-pack-card {
  position: fixed;
  bottom: 1em;
  left: 50%;
  transform: translateX(-50%);

  pointer-events: auto;

  box-sizing: border-box;
  width: calc(100% - 2em);
  max-width: 30em;
  max-height: calc(100% - 2em);
  overflow-y: auto;

  filter: drop-shadow(1px 1px 3px #0008);

  background-color: var(--theme-bg);
  color: var(--theme-fg);

  &-enter-active, &-leave-active {
    transition: opacity 0.3s;
  }

  &-enter-from, &-leave-to {
    opacity: 0;
  }

  > .title {
    line-height: 1.4em;
    text-align: center;
    font-weight: 600;

    padding: 0.5em;
    border-bottom: solid 1px var(--theme-bg-hover);
  }

  > .content {
    font-size: 0.8em;
    line-height: 1.4em;
    padding: 0.2em 1em;

    p, ol {
      margin: 0.7em 0;
    }

    ol {
      padding-left: 1.5em;

      li {
        margin: 0.4em 0;
      }
    }

    code {
      font-family: monospace;
      background-color: var(--theme-bg-hover);
      padding: 0.1em 0.3em;
      word-break: break-all;
    }
  }

  > .actions {
    display: flex;
    justify-content: flex-end;
    padding: 0.5em;

    button {
      font: inherit;
      color: inherit;
      cursor: pointer;
      line-height: 2em;
      padding: 0 1.5em;
      border: none;
      background-color: var(--theme-bg-hover);

      &:hover {
        background-color: var(--theme-bg-light);
      }

      &:active {
        background-color: var(--theme-fg-light);
        color: var(--theme-bg);
      }
    }
  }

  @media (max-width: $mobile-break) {
    bottom: 0.5em;
    width: calc(100% - 1em);
    font-size: 1.1em;
  }
}
</style>
