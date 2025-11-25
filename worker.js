export default {
  async fetch(request) {
    try {
      const reqUrl = new URL(request.url);
      const target = reqUrl.searchParams.get("target");
      if (!target) return new Response("Missing target", { status: 400 });

      const body = await request.text();
      const res = await fetch(target, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body
      });

      const text = await res.text();
      return new Response(text, {
        headers: {
          "Access-Control-Allow-Origin": "*",
          "Content-Type": "application/json",
        },
      });
    } catch (err) {
      return new Response(JSON.stringify({ error: err.message }), {
        status: 500,
        headers: { "Access-Control-Allow-Origin": "*" },
      });
    }
  }
};
