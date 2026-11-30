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

  /**
   * 办结 / 停用 / 批量通过这类动作把当前页最后一条也拿掉后，当前页会超出总页数（列表显示空页）。
   * 拉到一页空列表且 total 不为 0 时退到最后一页；返回 true 表示 pageNo 已改，调用方要重新拉一次。
   */
  function retreatIfOverflowed(listLength: number): boolean {
    if (listLength !== 0 || pageNo.value <= 1 || pageSize.value <= 0) return false
    const lastPage = Math.max(1, Math.ceil(total.value / pageSize.value))
    if (pageNo.value <= lastPage) return false
    pageNo.value = lastPage
    return true
  }

  return { pageNo, pageSize, total, loading, loaded, toFirstPage, retreatIfOverflowed }
}
