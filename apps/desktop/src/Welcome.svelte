<script lang="ts">
  import { Button } from "@figlock/ui";

  import Shell from "./Shell.svelte";

  /** Two ways in, as on iPhone, iPad and Android (FIG-434). Where an existing vault comes from is the next screen. */
  type Props = { onpick: (view: "create" | "open") => void };
  let { onpick }: Props = $props();
</script>

<Shell title="Welcome to FigLock" subtitle="Passwords, tokens and files. Only you can open them.">
  <div class="flex flex-col gap-2">
    <Button variant="primary" block onclick={() => onpick("create")}>Create a new vault</Button>
    <Button block onclick={() => onpick("open")}>Open an existing vault</Button>
  </div>
</Shell>
