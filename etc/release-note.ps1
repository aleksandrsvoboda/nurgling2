<#
  The release note the updater shows under "What's new". A merged pull request's commit
  subject is GitHub's "Merge pull request #N from owner/branch"; its body is the pull
  request's title, which is what players should read. Notes from earlier releases ride
  along in the previous manifest, so those are rewritten the same way.

  Prints the note to use. Needs the repository's history (fetch-depth 0).
#>
param(
    [string] $Note = "",
    [string] $Previous = ""
)

$merge = '^Merge pull request #(\d+) from \S+$'
$titles = @{}

# The first line of the merge commit's body is the pull request's title. A merge whose body
# was cleared falls back to the pull request's last commit (the merge's second parent).
function Get-PrTitle([string] $n) {
    if (-not $titles.ContainsKey($n)) {
        $title = ""
        $sha = git log -1 --format=%H --grep="^Merge pull request #$n from " HEAD
        if ($sha) {
            $body = git log -1 --format=%b $sha
            $title = @($body | Where-Object { $_.Trim() -ne "" } | Select-Object -First 1) -join ""
            if ($title.Trim() -eq "") { $title = (git log -1 --format=%s "$sha^2") -join "" }
        }
        $titles[$n] = $title.Trim()
    }
    return $titles[$n]
}

function Get-Description([string] $text) {
    if ($text -match $merge) {
        $title = Get-PrTitle $Matches[1]
        if ($title -ne "") { return $title }
    }
    return $text
}

if (($Previous -ne "") -and (Test-Path $Previous)) {
    $raw = [IO.File]::ReadAllText((Resolve-Path $Previous))
    $fixed = $raw
    foreach ($m in [regex]::Matches($raw, '"(Merge pull request #(\d+) from [^"\\]*)"')) {
        $title = Get-PrTitle $m.Groups[2].Value
        if ($title -ne "") { $fixed = $fixed.Replace($m.Value, (ConvertTo-Json $title)) }
    }
    if ($fixed -ne $raw) {
        [IO.File]::WriteAllText((Resolve-Path $Previous), $fixed, (New-Object Text.UTF8Encoding $false))
    }
}

Get-Description $Note
