import { ref, type Ref } from 'vue'

/** 列表页通用分页状态（文档 7.1：pageNo 默认 1，pageSize 默认 20，最大 100） */
export function usePaging(defaultPageSize = 20) {
  const pageNo: Ref<number> = ref(1)
  const pageSize: Ref<number> = ref(defaultPageSize)
  const total: Ref<number> = ref(0)
  const loading = ref(false)
  const loaded = ref(false)

  /** 筛选条件变化时回到第一页 */
  function toFirstPage(): void {
    pageNo.value = 1
  }

  return { pageNo, pageSize, total, loading, loaded, toFirstPage }
}
