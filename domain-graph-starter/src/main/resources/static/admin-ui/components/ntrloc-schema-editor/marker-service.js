// HTTP transport for marker CRUD, mirroring schema-service.js's shape -- kept separate from that
// file since markers aren't part of the schema-mutation batch system (authorization_marker isn't
// a schema_* table; creating a marker is a direct, immediate write, not staged into
// schemaViewModel.collectMutations()).
//
// Any component that writes a marker calls notifyMarkersChange() (done centrally here); any that
// displays markers subscribes with onMarkersChange and refetches.
const markerChangeListeners = new Set();

function onMarkersChange(listener) {
  markerChangeListeners.add(listener);
  return () => markerChangeListeners.delete(listener);
}

function notifyMarkersChange() {
  markerChangeListeners.forEach((listener) => listener());
}

const markerService = {
  async getMarkers() {
    const response = await fetch('/api/admin/markers', { credentials: 'include' });
    if (!response.ok) {
      const error = await response.json().catch(() => ({ message: 'Request failed: ' + response.status }));
      throw new Error(error.message || 'Request failed: ' + response.status);
    }
    return response.json();
  },

  async createMarker({ name, description, scopeKind, scopeId }) {
    const response = await fetch('/api/admin/markers', {
      method: 'POST',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, description, scopeKind, scopeId }),
    });
    if (!response.ok) {
      const error = await response.json().catch(() => ({ message: 'Request failed: ' + response.status }));
      throw new Error(error.message || 'Request failed: ' + response.status);
    }
    const marker = await response.json();
    notifyMarkersChange();
    return marker;
  },

  async updateMarker(id, { name, description }) {
    const response = await fetch(`/api/admin/markers/${id}`, {
      method: 'PUT',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, description }),
    });
    if (!response.ok) {
      const error = await response.json().catch(() => ({ message: 'Request failed: ' + response.status }));
      throw new Error(error.message || 'Request failed: ' + response.status);
    }
    const marker = await response.json();
    notifyMarkersChange();
    return marker;
  },

  async deleteMarker(id) {
    const response = await fetch(`/api/admin/markers/${id}`, {
      method: 'DELETE',
      credentials: 'include',
    });
    if (!response.ok) {
      const error = await response.json().catch(() => ({ message: 'Request failed: ' + response.status }));
      throw new Error(error.message || 'Request failed: ' + response.status);
    }
    notifyMarkersChange();
  },
};
