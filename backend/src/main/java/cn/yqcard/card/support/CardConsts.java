package cn.yqcard.card.support;

/**
 * card 模块内部常量（不对外）。参数键见附录 C；没有对应参数键的常量写在这里并在报告里列出。
 */
public final class CardConsts {
    private CardConsts() {
    }

    /** 批量 500 条：定时任务分批处理，保证单次 ≤ 5 分钟、可重跑。 */
    public static final int BATCH_SIZE = 500;
}
