package cn.yqcard.verify.mapper;

import cn.yqcard.verify.entity.VerifyAccountEntity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 核销端账号表 Mapper。【基座文件，只读】查询一律用 LambdaQueryWrapper，不要在这里加方法。 */
@Mapper
public interface VerifyAccountMapper extends BaseMapper<VerifyAccountEntity> {
}
