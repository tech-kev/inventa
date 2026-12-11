import * as React from "react"
import { cva, type VariantProps } from "class-variance-authority"
import { cn } from "cn"
import { Slot } from "radix-ui"

/** Buttons as in the prototype: primary (teal), tonal, outline, ghost, link and soft danger. */
const buttonVariants = cva(
  "group/button inline-flex shrink-0 cursor-pointer items-center justify-center gap-2 rounded-[14px] border border-transparent text-sm font-semibold whitespace-nowrap transition-[background-color,box-shadow,color,opacity] outline-none select-none focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-2 focus-visible:ring-offset-background disabled:pointer-events-none disabled:opacity-50 [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-4",
  {
    variants: {
      variant: {
        default: "bg-primary text-primary-foreground shadow-[inset_0_1px_0_rgba(255,255,255,.18)] hover:bg-primary/90",
        tonal: "bg-tonal text-tonal-foreground hover:bg-nav-active",
        secondary: "bg-tonal text-tonal-foreground hover:bg-nav-active",
        outline: "border-input bg-card text-foreground hover:bg-subtle aria-expanded:bg-subtle",
        ghost: "text-muted-foreground hover:bg-muted hover:text-foreground aria-expanded:bg-muted",
        destructive: "bg-danger-soft text-danger hover:bg-danger-soft/70",
        link: "h-auto px-1 text-primary hover:underline underline-offset-4",
        muted: "bg-muted text-foreground hover:bg-border",
      },
      size: {
        default: "h-11 px-4",
        lg: "h-12 px-5",
        sm: "h-9 rounded-[10px] px-3 text-xs",
        xs: "h-8 rounded-[10px] px-2.5 text-xs",
        icon: "size-11",
        "icon-sm": "size-9 rounded-[10px]",
        "icon-xs": "size-8 rounded-[10px]",
        "icon-lg": "size-12",
      },
    },
    defaultVariants: {
      variant: "default",
      size: "default",
    },
  }
)

function Button({
  className,
  variant = "default",
  size = "default",
  asChild = false,
  ...props
}: React.ComponentProps<"button"> &
  VariantProps<typeof buttonVariants> & {
    asChild?: boolean
  }) {
  const Comp = asChild ? Slot.Root : "button"

  return (
    <Comp
      data-slot="button"
      data-variant={variant}
      data-size={size}
      className={cn(buttonVariants({ variant, size, className }))}
      {...props}
    />
  )
}

export { Button, buttonVariants }
