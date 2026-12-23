<script lang="ts">
  import { Icon, TextField } from "@figlock/ui";

  type Props = {
    label?: string;
    value: string;
    help?: string;
    error?: string;
    autocomplete?: "off" | "new-password";
    focus?: boolean;
    disabled?: boolean;
    /** Show the eye button that reveals what was typed. */
    reveal?: boolean;
  };
  let {
    label = "Password",
    value = $bindable(),
    help,
    error,
    autocomplete = "off",
    focus = false,
    disabled = false,
    reveal = true,
  }: Props = $props();

  let shown = $state(false);
</script>

<TextField
  {label}
  type={shown ? "text" : "password"}
  bind:value
  {help}
  {error}
  {autocomplete}
  {focus}
  {disabled}
>
  {#snippet inside()}
    {#if reveal}
      <button
        type="button"
        {disabled}
        aria-label={shown ? "Hide password" : "Show password"}
        onclick={() => (shown = !shown)}
        class="inline-flex size-8 items-center justify-center rounded-(--radius-sm) text-text-secondary transition-colors duration-(--duration-fast) hover:bg-surface-sunken hover:text-text disabled:opacity-50"
      >
        <Icon name={shown ? "eye-off" : "eye"} />
      </button>
    {/if}
  {/snippet}
</TextField>
