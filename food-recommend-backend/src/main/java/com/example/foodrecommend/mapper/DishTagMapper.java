package com.example.foodrecommend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.foodrecommend.entity.DishTag;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

@Mapper
public interface DishTagMapper extends BaseMapper<DishTag> {

    @Select("SELECT * FROM dish_tag WHERE status = 1")
    List<DishTag> selectAllActive();

    @Select("SELECT * FROM dish_tag WHERE category = #{category} AND status = 1")
    List<DishTag> selectByCategory(@Param("category") String category);

    @Select("<script>" +
            "SELECT * FROM dish_tag WHERE status = 1 AND tag_name IN " +
            "<foreach collection='names' item='name' open='(' separator=',' close=')'>#{name}</foreach>" +
            "</script>")
    List<DishTag> selectByNames(@Param("names") Collection<String> names);

    @Select("SELECT * FROM dish_tag WHERE tag_name = #{name} LIMIT 1")
    DishTag selectByName(@Param("name") String name);
}
