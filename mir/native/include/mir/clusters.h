/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_CLUSTERS_H
#define MIR_CLUSTERS_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct mir_clusters mir_clusters;
typedef struct mir_cluster_result mir_cluster_result;

enum { MIR_CLUSTER_NEVER = 1, MIR_CLUSTER_NAVIGATION = 2, MIR_CLUSTER_SELECTED = 4 };

typedef struct mir_cluster_point {
    int64_t id, group;
    double x, y;
    uint32_t flags;
} mir_cluster_point;

typedef struct mir_cluster_item {
    int64_t key, id, group;
    double x, y, radius_px;
    size_t count;
} mir_cluster_item;

/* Serialize calls on each index. Results are immutable and can outlive the index. */
mir_clusters *mir_clusters_create(void);
void mir_clusters_destroy(mir_clusters *index);

/* Batch operations return 1 on success. Invalid input or allocation failure leaves
 * the catalog unchanged. Each ID must occur at most once per batch. Unknown
 * removals are harmless. Positions must be finite. Any defined flag forces a singleton. */
int mir_clusters_replace(mir_clusters *index, const mir_cluster_point *points, size_t count);
int mir_clusters_update(mir_clusters *index, const mir_cluster_point *upserts, size_t count,
                        const int64_t *removals, size_t removal_count);

/* Bounds include both edges and clip centroids after grouping. Scales and diameter
 * must be finite and positive. The pixel-space bounding-box diagonal bounds each
 * cluster. radius_px bounds distance from the reported centroid to any member.
 * selected_id may be null. Invalid arguments or allocation failure return null. */
mir_cluster_result *mir_clusters_query(const mir_clusters *index, double left, double top,
                                      double right, double bottom, double units_per_pixel_x,
                                      double units_per_pixel_y, double diameter_px,
                                      const int64_t *selected_id);
size_t mir_cluster_result_size(const mir_cluster_result *result);
const mir_cluster_item *mir_cluster_result_items(const mir_cluster_result *result);
/* Returns required capacity, or 0 for an invalid index. Writes all IDs in ascending
 * order only when the buffer is large enough. Item data is borrowed until destroy. */
size_t mir_cluster_result_members(const mir_cluster_result *result, size_t item_index,
                                  int64_t *out, size_t capacity);
void mir_cluster_result_destroy(mir_cluster_result *result);

#ifdef __cplusplus
}
#endif
#endif
