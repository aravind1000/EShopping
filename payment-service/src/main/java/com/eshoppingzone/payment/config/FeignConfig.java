package com.eshoppingzone.payment.config;
import feign.RequestInterceptor;
import org.springframework.context.annotation.*;
import org.springframework.web.context.request.*;
@Configuration
public class FeignConfig {
 @Bean public RequestInterceptor bearerRelay(){return template->{
  if(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes){
   String authorization=attributes.getRequest().getHeader("Authorization");
   if(authorization!=null)template.header("Authorization",authorization);
  }
 };}
}
