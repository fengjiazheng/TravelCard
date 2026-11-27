package cn.yqcard.common;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

/**
 * 分页入参：pageNo（默认 1）、pageSize（默认 20，最大 100）。
 */
public record PageQuery(long pageNo, long pageSize) {

    public static PageQuery of(Long pageNo, Long pageSize) {
        long p = pageNo == null || pageNo < 1 ? 1 : pageNo;
        long s = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 100);
        return new PageQuery(p, s);
    }

    public long offset() {
        return (pageNo - 1) * pageSize;
    }

    public <T> Page<T> toPage() {
        return new Page<>(pageNo, pageSize);
    }
}
