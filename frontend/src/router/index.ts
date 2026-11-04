import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '../stores/auth'
import LoginView from '../views/LoginView.vue'
import RegisterView from '../views/RegisterView.vue'
import ResumeListView from '../views/ResumeListView.vue'
import ResumeEditorView from '../views/ResumeEditorView.vue'
import JobResearchCreateView from '../views/JobResearchCreateView.vue'
import JobResearchDetailView from '../views/JobResearchDetailView.vue'
import ResumeAnalysisView from '../views/ResumeAnalysisView.vue'
import InterviewArchiveView from '../views/InterviewArchiveView.vue'
import InterviewSessionView from '../views/InterviewSessionView.vue'
import InterviewReportView from '../views/InterviewReportView.vue'
import ConversationView from '../views/ConversationView.vue'

declare module 'vue-router' {
  interface RouteMeta {
    requiresAuth?: boolean
  }
}

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/prepare' },
    { path: '/login', component: LoginView },
    { path: '/register', component: RegisterView },
    { path: '/prepare', component: ConversationView, meta: { requiresAuth: true } },
    { path: '/conversations/:id', component: ConversationView, props: true, meta: { requiresAuth: true } },
    { path: '/resumes', component: ResumeListView, meta: { requiresAuth: true } },
    { path: '/resumes/new', component: ResumeEditorView, meta: { requiresAuth: true } },
    { path: '/resumes/:id/edit', component: ResumeEditorView, props: true, meta: { requiresAuth: true } },
    { path: '/job-researches/new', component: JobResearchCreateView, meta: { requiresAuth: true } },
    { path: '/job-researches/:id', component: JobResearchDetailView, props: true, meta: { requiresAuth: true } },
    { path: '/resume-analyses/new', component: ResumeAnalysisView, meta: { requiresAuth: true } },
    { path: '/interviews', component: InterviewArchiveView, meta: { requiresAuth: true } },
    { path: '/interviews/new', redirect: '/prepare' },
    { path: '/interviews/:id', component: InterviewSessionView, props: true, meta: { requiresAuth: true } },
    { path: '/interviews/:id/report', component: InterviewReportView, props: true, meta: { requiresAuth: true } },
  ],
})

router.beforeEach((to) => {
  const auth = useAuthStore()
  if (to.meta.requiresAuth && !auth.isAuthenticated) return { path: '/login', query: { redirect: to.fullPath } }
  if ((to.path === '/login' || to.path === '/register') && auth.isAuthenticated) return '/resumes'
})

export default router
