// Requests to the mod. The header is what the bridge asks for (see BridgeRequests in the mod).
const HEADERS = {'X-Pantograph': '1'};

export class ApiError extends Error {
	constructor(status, message) {
		super(message);
		this.status = status;
	}
}

async function send(path, options) {
	const response = await fetch('/v1/' + path, options);
	const json = await response.json();
	if (!response.ok) {
		throw new ApiError(response.status, json.error);
	}
	return json;
}

export const get = path => send(path, {headers: HEADERS});

export const post = (path, body) => send(path, {
	method: 'POST',
	headers: {...HEADERS, 'Content-Type': 'application/json'},
	body: JSON.stringify(body)
});

/** An image of the game's (block icons, a head, ...), as a Blob. */
export async function image(path) {
	const response = await fetch(`/v1/map/${path}`, {headers: HEADERS});
	if (!response.ok) {
		throw new ApiError(response.status, 'No image');
	}
	return response.blob();
}

/**
 * A tile's image as a Blob; null with the status if there is none.
 *
 * @param request {page, number, wanted}: tells the mod which earlier requests it can drop (see TileRequests there)
 */
export async function tile(source, key, request, signal) {
	const response = await fetch(`/v1/map/tiles/${encodeURIComponent(source)}/${key.z}/${key.x}/${key.y}?${new URLSearchParams(request)}`, {headers: HEADERS, signal});
	return {status: response.status, blob: response.ok ? await response.blob() : null};
}
