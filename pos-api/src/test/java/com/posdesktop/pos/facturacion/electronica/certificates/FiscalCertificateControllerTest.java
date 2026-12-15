package com.posdesktop.pos.facturacion.electronica.certificates;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.posdesktop.pos.auth.exception.ForbiddenException;
import com.posdesktop.pos.auth.service.*;
import com.posdesktop.pos.facturacion.electronica.fiscal.*;
import com.posdesktop.pos.repositorio.relacional.*;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
class FiscalCertificateControllerTest {
 @Test void cashierCannotApproveAuthoritiesOrTriggerNetworkChecks(){var settings=mock(FiscalTrustSettingsService.class);var verifier=mock(FiscalCertificateTrustService.class);var dian=mock(DianSettingsRepository.class);var vault=mock(FiscalSecretVault.class);var controller=new FiscalCertificateController(settings,verifier,dian,vault,new FiscalJson(),mock(DianTransportSettingsRepository.class),mock(DianNumberingService.class));var request=new MockHttpServletRequest();request.setAttribute(AuthService.REQUEST_CONTEXT,new AuthSessionData(null,null,null,"user","User",Set.of("CAJERO"),Set.of("VENTAS_EDIT")));assertThrows(ForbiddenException.class,()->controller.settings("PRUEBAS",request));assertThrows(ForbiddenException.class,()->controller.save("PRUEBAS",null,request));assertThrows(ForbiddenException.class,()->controller.validate("PRUEBAS",request));verifyNoInteractions(settings,verifier,dian,vault);}
}
