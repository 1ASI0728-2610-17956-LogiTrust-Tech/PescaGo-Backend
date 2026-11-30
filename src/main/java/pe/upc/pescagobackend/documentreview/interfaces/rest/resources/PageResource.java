package pe.upc.pescagobackend.documentreview.interfaces.rest.resources;

import java.util.List;

public record PageResource<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
}
