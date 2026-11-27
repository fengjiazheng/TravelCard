package cn.yqcard.common;

import com.baomidou.mybatisplus.core.metadata.IPage;

import java.util.List;
import java.util.function.Function;

/**
 * 分页返回：{"list":[...],"total":n,"pageNo":1,"pageSize":20}（开发文档 7.1）。
 */
public record PageResult<T>(List<T> list, long total, long pageNo, long pageSize) {

    public static <T> PageResult<T> of(IPage<T> page) {
        return new PageResult<>(page.getRecords(), page.getTotal(), page.getCurrent(), page.getSize());
    }

    public static <T> PageResult<T> of(List<T> list, long total, long pageNo, long pageSize) {
        return new PageResult<>(list, total, pageNo, pageSize);
    }

    public static <T> PageResult<T> empty(long pageNo, long pageSize) {
        return new PageResult<>(List.of(), 0, pageNo, pageSize);
    }

    /** 把 IPage 的记录映射成 VO，保留分页信息。 */
    public <R> PageResult<R> map(Function<T, R> mapper) {
        return new PageResult<>(list.stream().map(mapper).toList(), total, pageNo, pageSize);
    }
}
