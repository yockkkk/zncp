package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.DishTagEvolution;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface DishTagEvolutionMapper extends BaseMapper<DishTagEvolution> {

    @Select("SELECT * FROM dish_tag_evolution WHERE dish_id = #{dishId} ORDER BY decayed_weight DESC LIMIT #{limit}")
    List<DishTagEvolution> selectTopTagsByDish(@Param("dishId") Long dishId, @Param("limit") int limit);

    @Select("SELECT * FROM dish_tag_evolution WHERE dish_id = #{dishId} AND tag_id = #{tagId} LIMIT 1")
    DishTagEvolution selectByDishAndTag(@Param("dishId") Long dishId, @Param("tagId") Long tagId);

    @Select("SELECT * FROM dish_tag_evolution WHERE dish_id = #{dishId} ORDER BY decayed_weight DESC")
    List<DishTagEvolution> selectAllByDish(@Param("dishId") Long dishId);
}
