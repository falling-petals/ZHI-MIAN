<script setup lang="ts">
import { Plus } from 'lucide-vue-next'

defineProps<{ title: string; required?: boolean; addLabel: string }>()
const emit = defineEmits<{ add: [] }>()
</script>

<template>
  <section class="editor-section">
    <header class="editor-section-head">
      <h2>
        {{ title }}
        <span v-if="required" class="required-mark">*</span>
        <span v-else class="optional-mark">可选</span>
      </h2>
    </header>
    <slot />
    <button type="button" class="entry-add" @click="emit('add')">
      <Plus :size="16" aria-hidden="true" />
      {{ addLabel }}
    </button>
  </section>
</template>
