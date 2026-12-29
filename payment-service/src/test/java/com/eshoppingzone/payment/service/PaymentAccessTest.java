package com.eshoppingzone.payment.service;
import com.eshoppingzone.payment.client.DeliveryClient;
import com.eshoppingzone.payment.dto.PaymentDto;
import com.eshoppingzone.payment.enums.UserRole;
import com.eshoppingzone.payment.exception.ForbiddenException;
import com.eshoppingzone.payment.security.UserPrincipal;
import org.junit.jupiter.api.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class PaymentAccessTest {
 private final DeliveryClient deliveries=mock(DeliveryClient.class);
 private final PaymentAccess access=new PaymentAccess(deliveries);
 private final PaymentDto payment=PaymentDto.builder().id(5L).orderId(20L).customerId(7L).amount(new java.math.BigDecimal("100.00")).build();
 private void user(Long id,UserRole role){var principal=UserPrincipal.builder().userId(id).role(role).enabled(true).build();SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,null,principal.getAuthorities()));}
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 @Test void customerCanReadOwnPayment(){user(7L,UserRole.CUSTOMER);assertDoesNotThrow(()->access.requireRead(payment));verifyNoInteractions(deliveries);}
 @Test void customerCannotReadAnotherPayment(){user(8L,UserRole.CUSTOMER);assertThrows(ForbiddenException.class,()->access.requireRead(payment));}
 @Test void merchantCannotAccessCustomerPayments(){user(7L,UserRole.MERCHANT);assertThrows(ForbiddenException.class,()->access.requireRead(payment));}
 @Test void unassignedCourierCannotCollect(){user(4L,UserRole.DELIVERY_AGENT);when(deliveries.getByOrderId(20L)).thenReturn(new DeliveryClient.DeliveryAccess(99L,"OUT_FOR_DELIVERY"));assertThrows(ForbiddenException.class,()->access.requireAssigned(payment,true));}
 @Test void assignedCourierMustBeOutForDeliveryBeforeCollecting(){user(4L,UserRole.DELIVERY_AGENT);when(deliveries.getByOrderId(20L)).thenReturn(new DeliveryClient.DeliveryAccess(4L,"PICKED_UP"));assertThrows(ForbiddenException.class,()->access.requireAssigned(payment,true));when(deliveries.getByOrderId(20L)).thenReturn(new DeliveryClient.DeliveryAccess(4L,"OUT_FOR_DELIVERY"));assertDoesNotThrow(()->access.requireAssigned(payment,true));}
 @Test void administratorsCanInspectPayments(){user(10L,UserRole.ADMIN);assertDoesNotThrow(()->access.requireRead(payment));verifyNoInteractions(deliveries);}
 private static final String SECRET="test-refund-signing-secret-at-least-32-characters";
 @BeforeEach void configureSecret(){org.springframework.test.util.ReflectionTestUtils.setField(access,"refundSecret",SECRET);}
 private String proof(java.time.Instant now){return com.eshoppingzone.payment.security.CancellationRefundProof.issue(SECRET,payment.getId(),payment.getOrderId(),payment.getCustomerId(),payment.getAmount(),now);}
 @Test void directCustomerRefundRequiresCancellationAuthorization(){user(7L,UserRole.CUSTOMER);assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),null));verifyNoInteractions(deliveries);}
 @Test void customerCancellationProofAllowsExactRefundWithoutDeliveryCallback(){user(7L,UserRole.CUSTOMER);assertDoesNotThrow(()->access.requireRefund(payment,new java.math.BigDecimal("100.0"),proof(java.time.Instant.now())));verifyNoInteractions(deliveries);}
 @Test void cancellationProofCannotBeReusedForAnotherPaymentOrderCustomerOrAmount(){
  user(7L,UserRole.CUSTOMER);String signed=proof(java.time.Instant.now());
  for(PaymentDto other: java.util.List.of(PaymentDto.builder().id(6L).orderId(20L).customerId(7L).amount(payment.getAmount()).build(),PaymentDto.builder().id(5L).orderId(21L).customerId(7L).amount(payment.getAmount()).build(),PaymentDto.builder().id(5L).orderId(20L).customerId(8L).amount(payment.getAmount()).build()))assertThrows(ForbiddenException.class,()->access.requireRefund(other,other.getAmount(),signed));
  assertThrows(ForbiddenException.class,()->access.requireRefund(payment,new java.math.BigDecimal("101"),signed));
 }
 @Test void expiredFutureMalformedAndTamperedCancellationProofsAreRejected(){user(7L,UserRole.CUSTOMER);String signed=proof(java.time.Instant.now());for(String invalid:java.util.List.of(proof(java.time.Instant.now().minusSeconds(91)),proof(java.time.Instant.now().plusSeconds(11)),"not-a-proof",signed.substring(0,signed.length()-4)+"AAAA"))assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),invalid));}
 @Test void administratorRefundRequiresExactAmountAndUndeliveredShipment(){user(10L,UserRole.ADMIN);when(deliveries.getByOrderId(20L)).thenReturn(new DeliveryClient.DeliveryAccess(4L,"DELIVERED"));assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),null));when(deliveries.getByOrderId(20L)).thenReturn(new DeliveryClient.DeliveryAccess(4L,"CREATED"));assertDoesNotThrow(()->access.requireRefund(payment,payment.getAmount(),null));assertThrows(ForbiddenException.class,()->access.requireRefund(payment,java.math.BigDecimal.ONE,null));}
 @Test void administratorCannotRefundWhenDeliveryCannotBeVerified(){user(10L,UserRole.ADMIN);when(deliveries.getByOrderId(20L)).thenThrow(new IllegalStateException("Unavailable"));assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),null));}

 @Test void approvedReturnAuthorizationAllowsDeliveredRefundAndBindsReturnId(){
  user(10L,UserRole.ADMIN);
  String signed=com.eshoppingzone.payment.security.ReturnRefundProof.issue(SECRET,5L,20L,7L,31L,payment.getAmount(),java.time.Instant.now());
  assertDoesNotThrow(()->access.requireRefund(payment,payment.getAmount(),null,31L,signed));
  assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),null,32L,signed));
  assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),null,null,signed));
  assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),null,31L,proof(java.time.Instant.now())));
  verifyNoInteractions(deliveries);
 }

 @Test void returnProofDoesNotGrantAccessToAnotherCustomersAccount(){
  user(8L,UserRole.CUSTOMER);
  String signed=com.eshoppingzone.payment.security.ReturnRefundProof.issue(SECRET,5L,20L,7L,31L,payment.getAmount(),java.time.Instant.now());
  assertThrows(ForbiddenException.class,()->access.requireRefund(payment,payment.getAmount(),null,31L,signed));
 }

}
