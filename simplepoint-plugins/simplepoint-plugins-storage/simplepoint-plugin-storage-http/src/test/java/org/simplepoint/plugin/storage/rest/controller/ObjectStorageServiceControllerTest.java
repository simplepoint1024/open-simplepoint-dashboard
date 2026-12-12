package org.simplepoint.plugin.storage.rest.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.storage.api.service.ObjectStorageObjectService;
import org.simplepoint.plugin.storage.api.spi.ObjectStorageReadResult;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ObjectStorageServiceControllerTest {

  @Test
  void matchingIfNoneMatchReturnsNotModifiedWithoutReadingObjectStream() throws Exception {
    ObjectStorageObjectService service = mock(ObjectStorageObjectService.class);
    var mvc = MockMvcBuilders.standaloneSetup(new ObjectStorageServiceController(service)).build();

    mvc.perform(
            get("/object-storage/images/img-1")
                .param("w", "100")
                .header(HttpHeaders.IF_NONE_MATCH, "\"img-img-1-w128\""))
        .andExpect(status().isNotModified())
        .andExpect(header().string(HttpHeaders.ETAG, "\"img-img-1-w128\""))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, max-age=86400"));

    verify(service).assertImageReadable("img-1");
    verify(service, never()).downloadImage(anyString(), any());
    verify(service, never()).downloadImage(anyString());
  }

  @Test
  void matchingIfNoneMatchStillReturnsNotFoundWhenImageIsMissingOrUnauthorized() throws Exception {
    ObjectStorageObjectService service = mock(ObjectStorageObjectService.class);
    doThrow(new NoSuchElementException("图片不存在: img-deleted"))
        .when(service)
        .assertImageReadable("img-deleted");
    var mvc = MockMvcBuilders.standaloneSetup(new ObjectStorageServiceController(service)).build();

    mvc.perform(
            get("/object-storage/images/img-deleted")
                .header(HttpHeaders.IF_NONE_MATCH, "\"img-img-deleted\""))
        .andExpect(status().isNotFound());

    verify(service, never()).downloadImage(anyString(), any());
  }

  @Test
  void nonMatchingEtagDownloadsImageAndReturnsNormalizedEtag() throws Exception {
    ObjectStorageObjectService service = mock(ObjectStorageObjectService.class);
    when(service.downloadImage("img-2", 64))
        .thenReturn(
            new ObjectStorageReadResult(
                new ByteArrayInputStream(new byte[] {1, 2, 3, 4}),
                "image/png",
                4L,
                "avatar.png"));
    var mvc = MockMvcBuilders.standaloneSetup(new ObjectStorageServiceController(service)).build();

    mvc.perform(get("/object-storage/images/img-2").param("w", "64"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.ETAG, "\"img-img-2-w64\""));

    verify(service).downloadImage("img-2", 64);
  }
}
