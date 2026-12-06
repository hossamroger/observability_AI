package ae.sharjah.digital.observability.api;

import ae.sharjah.digital.observability.service.ServiceCatalogService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServiceCatalogControllerTest {
    private MockEnvironment environment(String profile){
        MockEnvironment environment=new MockEnvironment();
        environment.setActiveProfiles(profile);
        return environment;
    }
    @Test void localWritesRequireLoopbackAndLocalProfile(){
        ServiceCatalogService service=mock(ServiceCatalogService.class);
        ServiceCatalogController controller=new ServiceCatalogController(service,environment("local"),true,false);
        MockHttpServletRequest request=new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        assertTrue(controller.canWrite(request));
        request.setRemoteAddr("192.0.2.1");
        assertFalse(controller.canWrite(request));
        request.setRemoteAddr("127.0.0.1");
        assertFalse(new ServiceCatalogController(service,environment("weblogic"),true,false).canWrite(request));
        assertFalse(new ServiceCatalogController(service,environment("local"),false,false).canWrite(request));
    }
    @Test void productionRequiresEnabledFlagAndAuthenticatedAdminRole(){
        ServiceCatalogService service=mock(ServiceCatalogService.class);
        MockHttpServletRequest request=new MockHttpServletRequest();
        ServiceCatalogController controller=new ServiceCatalogController(service,environment("weblogic"),false,true);
        request.addUserRole("OBS_CATALOG_ADMIN");
        assertFalse(controller.canWrite(request));
        request.setUserPrincipal(()->"example-admin");
        assertTrue(controller.canWrite(request));
        assertFalse(new ServiceCatalogController(service,environment("weblogic"),false,false).canWrite(request));
    }
    @Test void deniedWriteNeverCallsService(){
        ServiceCatalogService service=mock(ServiceCatalogService.class);
        ServiceCatalogController controller=new ServiceCatalogController(service,environment("weblogic"),false,false);
        assertEquals(HttpStatus.FORBIDDEN,assertThrows(ResponseStatusException.class,
                ()->controller.replace(new ServiceCatalogController.Replacement(),new MockHttpServletRequest())).getStatus());
        verifyNoInteractions(service);
    }
}
