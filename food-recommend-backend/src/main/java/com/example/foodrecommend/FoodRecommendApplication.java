package com.example.foodrecommend;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
// lazyInitialization：Mapper 按需创建。修复 @WebMvcTest 切片无 SqlSessionFactory 导致
// MapperFactoryBean 急切创建失败的预存问题（完整上下文中行为不变，注入时按需创建）。
@MapperScan(value = "com.example.foodrecommend.mapper", lazyInitialization = "true")
public class FoodRecommendApplication {
    public static void main(String[] args) {
        SpringApplication.run(FoodRecommendApplication.class, args);
    }
}
