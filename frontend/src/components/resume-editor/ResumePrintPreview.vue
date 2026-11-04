<script setup lang="ts">
import { ref } from 'vue'
import type { ResumeStructuredData } from '../../types/api'

defineProps<{ title: string; data: ResumeStructuredData }>()

const sheet = ref<HTMLElement | null>(null)

function present(value: string | null | undefined) {
  return Boolean(value?.trim())
}

function measureContentHeight() {
  return sheet.value?.scrollHeight ?? 0
}

function setPrintScale(scale: number) {
  sheet.value?.style.setProperty('--resume-print-scale', String(scale))
}

function clearPrintScale() {
  sheet.value?.style.removeProperty('--resume-print-scale')
}

defineExpose({ measureContentHeight, setPrintScale, clearPrintScale })
</script>

<template>
  <article ref="sheet" class="resume-print-sheet" aria-hidden="true">
    <header class="resume-print-header">
      <div>
        <h1>{{ data.contact?.name || title || '个人简历' }}</h1>
        <p v-if="data.targetRole">{{ data.targetRole }}</p>
      </div>
      <ul class="resume-print-contact">
        <li v-if="present(data.contact?.phone)">{{ data.contact?.phone }}</li>
        <li v-if="present(data.contact?.email)">{{ data.contact?.email }}</li>
        <li v-if="present(data.contact?.city)">{{ data.contact?.city }}</li>
      </ul>
    </header>

    <section v-if="data.skills.length" class="resume-print-section">
      <h2>专业技能</h2>
      <p class="resume-print-skills">{{ data.skills.join(' · ') }}</p>
    </section>

    <section v-if="data.education.length" class="resume-print-section">
      <h2>教育经历</h2>
      <article v-for="(item, index) in data.education" :key="`print-education-${index}`" class="resume-print-entry">
        <header><strong>{{ item.school || '教育经历' }}</strong><time v-if="item.period">{{ item.period }}</time></header>
        <p>{{ [item.degree, item.major].filter(Boolean).join(' · ') }}</p>
      </article>
    </section>

    <section v-if="data.workExperience.length" class="resume-print-section">
      <h2>实习 / 工作经历</h2>
      <article v-for="(item, index) in data.workExperience" :key="`print-work-${index}`" class="resume-print-entry">
        <header><strong>{{ item.organization || item.role || '工作经历' }}</strong><time v-if="item.period">{{ item.period }}</time></header>
        <p v-if="item.organization && item.role" class="resume-print-role">{{ item.role }}</p>
        <p v-if="item.description">{{ item.description }}</p>
        <ul v-if="item.highlights.length"><li v-for="highlight in item.highlights" :key="highlight">{{ highlight }}</li></ul>
      </article>
    </section>

    <section v-if="data.projects.length" class="resume-print-section">
      <h2>项目经历</h2>
      <article v-for="(item, index) in data.projects" :key="`print-project-${index}`" class="resume-print-entry">
        <header><strong>{{ item.name || '项目经历' }}</strong><time v-if="item.period">{{ item.period }}</time></header>
        <p v-if="item.role" class="resume-print-role">{{ item.role }}</p>
        <p v-if="item.background">{{ item.background }}</p>
        <p v-if="item.description">{{ item.description }}</p>
        <p v-if="item.technologyStack"><b>技术栈：</b>{{ item.technologyStack }}</p>
        <p v-if="item.result"><b>项目成果：</b>{{ item.result }}</p>
        <ul v-if="item.highlights.length"><li v-for="highlight in item.highlights" :key="highlight">{{ highlight }}</li></ul>
      </article>
    </section>

    <section v-if="data.honors.length" class="resume-print-section">
      <h2>荣誉奖项</h2>
      <ul><li v-for="item in data.honors" :key="item">{{ item }}</li></ul>
    </section>
  </article>
</template>
