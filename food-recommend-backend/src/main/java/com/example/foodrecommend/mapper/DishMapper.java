package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.Dish;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface DishMapper extends BaseMapper<Dish> {

    @Select("<script>SELECT * FROM dish WHERE id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    List<Dish> selectByIds(List<Long> ids);

    /**
     * CFG-2：原子扣减库存并累加销量，参数全部走占位符绑定（替代原先的字符串拼接 SQL）。
     * {@code stock >= quantity} 作为更新条件，命中 0 行即代表库存不足。
     */
    @Update("UPDATE dish SET stock = stock - #{quantity}, sales = sales + #{quantity} "
            + "WHERE id = #{id} AND stock >= #{quantity}")
    int deductStock(@Param("id") Long id, @Param("quantity") int quantity);

    /**
     * CON-4：退菜/取消时回补库存并冲减销量（销量下限为 0，避免负值）。
     * 幂等性由调用方在菜品状态机（{@link com.example.foodrecommend.enums.DishStatus}）中保证：
     * 仅允许 {@code PENDING/COOKING/READY → RETURNED} 的首次迁移触发回补。
     */
    @Update("UPDATE dish SET stock = stock + #{quantity}, sales = CASE WHEN sales >= #{quantity} THEN sales - #{quantity} ELSE 0 END WHERE id = #{id}")
    int restoreStock(@Param("id") Long id, @Param("quantity") int quantity);
}
