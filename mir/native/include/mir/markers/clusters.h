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

/// Mutable spatial index. Serialize access to each instance.
typedef struct mir_clusters mir_clusters;
/// An owned, immutable query snapshot with exact membership.
typedef struct mir_cluster_result mir_cluster_result;

enum { MIR_CLUSTER_NEVER = 1, MIR_CLUSTER_NAVIGATION = 2, MIR_CLUSTER_SELECTED = 4 };

/// A unique signed ID and finite plane coordinates. Only unflagged points of the same group
/// can aggregate. Any combination of the declared exclusion flags displays a singleton.
typedef struct mir_cluster_point {
    int64_t id, group;
    double x, y;
    uint32_t flags;
} mir_cluster_point;

/// One centroid in plane units. key identifies the item in the result; id is an actual member.
/// count includes members outside the window. radius_px bounds their distance from the centroid.
typedef struct mir_cluster_item {
    int64_t key, id, group;
    double x, y, radius_px;
    size_t count;
} mir_cluster_item;

/** Creates an empty index, returning NULL on allocation failure. Destroy it with mir_clusters_destroy. */
mir_clusters *mir_clusters_create(void);
/// Releases an index. Existing snapshots remain valid. Accepts NULL.
void mir_clusters_destroy(mir_clusters *index);

/** Replaces the entire catalog, returning 1 on success. Supply unique IDs and finite coordinates.
 * Zero count clears the catalog. Input arrays are borrowed for this call. Invalid input or allocation
 * failure returns 0 and preserves the previous catalog. */
int mir_clusters_replace(mir_clusters *index, const mir_cluster_point *points, size_t count);
/// Applies upserts and removals atomically. An ID may occur at most once across both arrays.
/// Removing an unknown ID succeeds. Returns 1 on success or 0 with the old catalog intact.
int mir_clusters_update(mir_clusters *index, const mir_cluster_point *upserts, size_t count,
                        const int64_t *removals, size_t removal_count);

/** Bounds include both edges and clip centroids after grouping. Scales and diameter
 * must be finite and positive. The pixel-space bounding-box diagonal bounds each
 * cluster. radius_px bounds distance from the reported centroid to any member.
 * selected_id may be null. Invalid arguments or allocation failure return null. */
mir_cluster_result *mir_clusters_query(const mir_clusters *index, double left, double top,
                                      double right, double bottom, double units_per_pixel_x,
                                      double units_per_pixel_y, double diameter_px,
                                      const int64_t *selected_id);
/// Returns the number of items in the snapshot, or zero for NULL.
size_t mir_cluster_result_size(const mir_cluster_result *result);
/// Borrows result_size consecutive items until mir_cluster_result_destroy. Use the count
/// before indexing; an empty result has no readable elements.
const mir_cluster_item *mir_cluster_result_items(const mir_cluster_result *result);
/** Returns required capacity, or 0 for an invalid index. Writes all IDs in ascending
 * order only when the buffer is large enough. Item data is borrowed until destroy. */
size_t mir_cluster_result_members(const mir_cluster_result *result, size_t item_index,
                                  int64_t *out, size_t capacity);
/// Releases the snapshot and invalidates borrowed item pointers. Accepts NULL.
void mir_cluster_result_destroy(mir_cluster_result *result);

#ifdef __cplusplus
}
#endif
#endif
